//! Turns ten seconds of music into numbers for its style, with two small neural networks that others have trained: one
//! on many kinds of sound, which is in here, and the one in `mood.rs`. See `model.py` for where they come from.

use std::f32::consts::PI;

use crate::mood::{self, Mood};
use crate::reader::Reader;
use crate::spectrum::{triangle, Spectrum};
use crate::{add_times, resampled, Failure};

pub const RATE: u32 = 32000;
pub const SECONDS: usize = 10;

/// How many numbers there are: first those of the network in here, then those of the other.
pub const SIZE: usize = OWN + mood::SIZE;
const OWN: usize = 384;

const LENGTH: usize = RATE as usize * SECONDS;
const HOP: usize = 320;
const WINDOW: usize = 800;
const SPECTRUM: usize = 1024;
const BANDS: usize = 128;

/// Collects parts of a song and takes the average of their styles.
pub struct Styling {
    spectrum: Spectrum,
    network: Network,
    mood: Mood,
    rate: u32,
    channels: usize,
    part: Vec<f32>,
    sum: Vec<f32>,
    parts: usize,
}

impl Styling {
    pub fn new(model: &[u8], rate: u32, channels: usize) -> Result<Self, Failure> {
        if channels == 0 || !(4_000..=768_000).contains(&rate) {
            return Err(format!("{channels} channels at {rate} Hz").into());
        }
        let mut reader = Reader(model);
        if reader.take(4)? != b"CRS2" {
            return Err("Not a model".into());
        }
        Ok(Self {
            spectrum: spectrum(),
            network: Network::read(&mut reader)?,
            mood: Mood::read(&mut reader)?,
            rate,
            channels,
            part: Vec::new(),
            sum: vec![0.; SIZE],
            parts: 0,
        })
    }

    /// Whole frames, with the channels after each other. Returns whether the part needs more.
    pub fn add(&mut self, mut samples: impl Iterator<Item = f32>) -> bool {
        let scale = 1. / self.channels as f32;
        let enough = self.enough();
        while self.part.len() < enough {
            let Some(first) = samples.next() else { return true };
            self.part.push((first + samples.by_ref().take(self.channels - 1).sum::<f32>()) * scale);
        }
        false
    }

    fn enough(&self) -> usize {
        self.rate as usize * SECONDS
    }

    /// What was added since the last time is one part. One that is too short is left out.
    pub fn end_part(&mut self) -> Result<(), Failure> {
        let part = std::mem::take(&mut self.part);
        if part.len() < self.enough() {
            return Ok(());
        }
        let mut sound = resampled(&part, self.rate, RATE)?;
        sound.resize(LENGTH, 0.);
        let mut numbers = self.network.run(picture_of(&sound, &self.spectrum))?;
        numbers.extend(self.mood.of(&resampled(&part, self.rate, mood::RATE)?)?);
        for (sum, number) in self.sum.iter_mut().zip(numbers) {
            *sum += number;
        }
        self.parts += 1;
        Ok(())
    }

    pub fn finish(self) -> Result<Vec<f32>, Failure> {
        if self.parts == 0 {
            return Err("Too short".into());
        }
        let numbers: Vec<f32> = self.sum.iter().map(|sum| sum / self.parts as f32).collect();
        if numbers.iter().any(|number| !number.is_finite()) {
            return Err("Nothing to measure".into());
        }
        Ok(numbers)
    }
}

fn spectrum() -> Spectrum {
    let mel = |frequency: f32| 1127. * (1. + frequency / 700.).ln();
    let step = mel(15_000.) / (BANDS + 1) as f32;
    let window = (0..WINDOW).map(|at| 0.5 - 0.5 * (2. * PI * at as f32 / (WINDOW - 1) as f32).cos()).collect();
    Spectrum::new(RATE, SPECTRUM, HOP, window, BANDS, |band, at| {
        triangle(mel(at), band as f32 * step, (band + 1) as f32 * step, (band + 2) as f32 * step)
    })
}

/// The kind of spectrogram that the network was trained on.
fn picture_of(sound: &[f32], spectrum: &Spectrum) -> Image {
    let sharp: Vec<f32> = sound.windows(2).map(|pair| pair[1] - 0.97 * pair[0]).collect();
    let width = spectrum.moments(sharp.len());
    let mut image = Image::new(1, BANDS, width);
    spectrum.of(&sharp, |band, moment, power| image.values[band * width + moment] = ((power + 0.00001).ln() + 4.5) / 5.);
    image
}

/// Channel after channel, each row by row.
#[derive(Clone)]
struct Image {
    channels: usize,
    height: usize,
    width: usize,
    values: Vec<f32>,
}

impl Image {
    fn new(channels: usize, height: usize, width: usize) -> Self {
        Self { channels, height, width, values: vec![0.; channels * height * width] }
    }

    fn averages(&self) -> Vec<f32> {
        let size = self.height * self.width;
        self.values.chunks_exact(size).map(|channel| channel.iter().sum::<f32>() / size as f32).collect()
    }
}

struct Convolution {
    input: usize,
    output: usize,
    kernel: usize,
    stride: usize,
    groups: usize,
    weights: Vec<f32>,
    bias: Vec<f32>,
}

struct Dense {
    weights: Vec<f32>,
    bias: Vec<f32>,
}

enum Step {
    Convolve(Convolution),
    Relu,
    HardSwish,
    /// Makes channels stronger or weaker, going by the average of each.
    Attend(Dense, Dense),
    Remember,
    AddRemembered,
}

struct Network {
    steps: Vec<Step>,
}

impl Network {
    fn read(reader: &mut Reader) -> Result<Self, Failure> {
        let mut steps = Vec::new();
        loop {
            steps.push(match reader.take(1)?[0] {
                0 => return Ok(Self { steps }),
                1 => {
                    let (input, output, kernel, stride, groups) =
                        (reader.size()?, reader.size()?, reader.size()?, reader.size()?, reader.size()?);
                    let known = match groups {
                        1 => kernel == 1 && stride == 1 || kernel == 3,
                        _ => groups == input && groups == output && kernel % 2 == 1,
                    };
                    if !known || stride == 0 || input == 0 {
                        return Err("A step that isn't built in".into());
                    }
                    Step::Convolve(Convolution {
                        input,
                        output,
                        kernel,
                        stride,
                        groups,
                        weights: reader.numbers(output * input / groups * kernel * kernel)?,
                        bias: reader.numbers(output)?,
                    })
                }
                2 => Step::Relu,
                3 => Step::HardSwish,
                4 => {
                    let (outer, inner) = (reader.size()?, reader.size()?);
                    Step::Attend(
                        Dense { weights: reader.numbers(outer * inner)?, bias: reader.numbers(inner)? },
                        Dense { weights: reader.numbers(outer * inner)?, bias: reader.numbers(outer)? },
                    )
                }
                5 => Step::Remember,
                6 => Step::AddRemembered,
                _ => return Err("An unknown step".into()),
            });
        }
    }

    fn run(&self, mut image: Image) -> Result<Vec<f32>, Failure> {
        let mut remembered = None;
        for step in &self.steps {
            match step {
                Step::Convolve(convolution) => {
                    if convolution.input != image.channels {
                        return Err("Steps that don't fit together".into());
                    }
                    image = convolution.run(&image);
                }
                Step::Relu => image.values.iter_mut().for_each(|value| *value = value.max(0.)),
                Step::HardSwish => image.values.iter_mut().for_each(|value| *value *= (*value / 6. + 0.5).clamp(0., 1.)),
                Step::Attend(inner, outer) => {
                    let mut middle = inner.run(&image.averages());
                    middle.iter_mut().for_each(|value| *value = value.max(0.));
                    let size = image.height * image.width;
                    for (channel, strength) in image.values.chunks_exact_mut(size).zip(outer.run(&middle)) {
                        let strength = 1. / (1. + (-strength).exp());
                        channel.iter_mut().for_each(|value| *value *= strength);
                    }
                }
                Step::Remember => remembered = Some(image.values.clone()),
                Step::AddRemembered => {
                    for (value, before) in image.values.iter_mut().zip(remembered.take().ok_or("Nothing to add")?) {
                        *value += before;
                    }
                }
            }
        }
        let numbers = image.averages();
        if numbers.len() == OWN { Ok(numbers) } else { Err("Another number of numbers".into()) }
    }
}

impl Dense {
    fn run(&self, input: &[f32]) -> Vec<f32> {
        let rows = self.weights.chunks_exact(input.len());
        rows.zip(&self.bias).map(|(row, bias)| bias + row.iter().zip(input).map(|(a, b)| a * b).sum::<f32>()).collect()
    }
}

impl Convolution {
    fn run(&self, image: &Image) -> Image {
        if self.kernel == 1 {
            return self.mix(image);
        }
        let mut out = Image::new(self.output, image.height.div_ceil(self.stride), image.width.div_ceil(self.stride));
        let size = image.height * image.width;
        let square = self.kernel * self.kernel;
        for (channel, target) in out.values.chunks_exact_mut(out.height * out.width).enumerate() {
            target.fill(self.bias[channel]);
            let sources = if self.groups == 1 { 0..self.input } else { channel..channel + 1 };
            for (at, source) in sources.enumerate() {
                let weights = &self.weights[(channel * self.input / self.groups + at) * square..][..square];
                self.slide(&image.values[source * size..][..size], image.width, weights, target, out.width);
            }
        }
        out
    }

    /// Adds one channel to another, each point with those around it.
    fn slide(&self, from: &[f32], width: usize, weights: &[f32], to: &mut [f32], to_width: usize) {
        let edge = self.kernel / 2;
        let height = from.len() / width;
        // With empty space at both ends, so that every point has the same number around it.
        let mut row = vec![0.; width + 2 * edge];
        for (y, target) in to.chunks_exact_mut(to_width).enumerate() {
            for down in 0..self.kernel {
                let Some(source) = (y * self.stride + down).checked_sub(edge).filter(|&source| source < height) else { continue };
                row[edge..edge + width].copy_from_slice(&from[source * width..][..width]);
                for (right, weight) in weights[down * self.kernel..][..self.kernel].iter().enumerate() {
                    if self.stride == 1 {
                        target.iter_mut().zip(&row[right..]).for_each(|(sum, value)| *sum = add_times(*sum, *value, *weight));
                    } else {
                        target.iter_mut().zip(row[right..].iter().step_by(self.stride)).for_each(|(sum, value)| *sum = add_times(*sum, *value, *weight));
                    }
                }
            }
        }
    }

    /// Every channel becomes a mix of all others, point by point. Most of the time goes into this.
    fn mix(&self, image: &Image) -> Image {
        /// Few enough points to stay close to the processor.
        const BLOCK: usize = 256;
        let mut out = Image::new(self.output, image.height, image.width);
        let size = image.height * image.width;
        for start in (0..size).step_by(BLOCK) {
            let end = (start + BLOCK).min(size);
            for (channel, weights) in self.weights.chunks_exact(self.input).enumerate() {
                let target = &mut out.values[channel * size + start..channel * size + end];
                target.fill(self.bias[channel]);
                let source = |channel: usize| &image.values[channel * size + start..channel * size + end];
                let mut fours = weights.chunks_exact(4);
                for (four, weights) in fours.by_ref().enumerate() {
                    let (a, b, c, d) = (source(four * 4), source(four * 4 + 1), source(four * 4 + 2), source(four * 4 + 3));
                    for ((((sum, a), b), c), d) in target.iter_mut().zip(a).zip(b).zip(c).zip(d) {
                        *sum = add_times(add_times(add_times(add_times(*sum, *a, weights[0]), *b, weights[1]), *c, weights[2]), *d, weights[3]);
                    }
                }
                let done = self.input - fours.remainder().len();
                for (at, weight) in fours.remainder().iter().enumerate() {
                    target.iter_mut().zip(source(done + at)).for_each(|(sum, value)| *sum = add_times(*sum, *value, *weight));
                }
            }
        }
        out
    }
}
