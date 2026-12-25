//! Turns ten seconds of music into numbers for its style, with a small neural network that others have trained on
//! many kinds of sound. See `model.py` for where it comes from.

use std::f32::consts::PI;
use std::sync::Arc;

use realfft::{RealFftPlanner, RealToComplex};

use crate::{resampled, Failure};

pub const RATE: u32 = 32000;
pub const SECONDS: usize = 10;

/// How many numbers there are.
pub const SIZE: usize = 384;

const LENGTH: usize = RATE as usize * SECONDS;
const HOP: usize = 320;
const WINDOW: usize = 800;
const SPECTRUM: usize = 1024;
const BANDS: usize = 128;

/// Collects parts of a song and takes the average of their styles.
pub struct Styling {
    picture: Picture,
    network: Network,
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
        Ok(Self {
            picture: Picture::new(),
            network: Network::read(model)?,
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
        let mut sound = if self.rate == RATE { part } else { resampled(&part, self.rate, RATE)? };
        sound.resize(LENGTH, 0.);
        let numbers = self.network.run(self.picture.of(&sound))?;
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

/// Makes the kind of spectrogram that the network was trained on.
struct Picture {
    transform: Arc<dyn RealToComplex<f32>>,
    window: Vec<f32>,
    /// For each band the first frequency in it, and how much each one from there counts.
    bands: Vec<(usize, Vec<f32>)>,
}

impl Picture {
    fn new() -> Self {
        let mel = |frequency: f32| 1127. * (1. + frequency / 700.).ln();
        let highest = mel(15_000.);
        let step = highest / (BANDS + 1) as f32;
        let bands = (0..BANDS)
            .map(|band| {
                let (left, middle, right) = (band as f32 * step, (band + 1) as f32 * step, (band + 2) as f32 * step);
                let weight = |bin: usize| {
                    let at = mel(bin as f32 * RATE as f32 / SPECTRUM as f32);
                    ((at - left) / (middle - left)).min((right - at) / (right - middle)).max(0.)
                };
                let bins: Vec<usize> = (0..SPECTRUM / 2).filter(|&bin| weight(bin) > 0.).collect();
                match (bins.first(), bins.last()) {
                    (Some(&first), Some(&last)) => (first, (first..=last).map(weight).collect()),
                    _ => (0, Vec::new()),
                }
            })
            .collect();
        Self {
            transform: RealFftPlanner::new().plan_fft_forward(SPECTRUM),
            window: (0..WINDOW).map(|at| 0.5 - 0.5 * (2. * PI * at as f32 / (WINDOW - 1) as f32).cos()).collect(),
            bands,
        }
    }

    fn of(&self, sound: &[f32]) -> Image {
        let sharp: Vec<f32> = sound.windows(2).map(|pair| pair[1] - 0.97 * pair[0]).collect();
        let last = sharp.len() as isize - 1;
        let width = sharp.len() / HOP + 1;
        let mut image = Image::new(1, BANDS, width);
        let mut input = self.transform.make_input_vec();
        let mut output = self.transform.make_output_vec();
        let mut scratch = self.transform.make_scratch_vec();
        for column in 0..width {
            input.fill(0.);
            let start = (column * HOP) as isize - (WINDOW / 2) as isize;
            for (at, weight) in self.window.iter().enumerate() {
                // Beyond the ends it goes back the way it came.
                let from = (start + at as isize).abs();
                let from = if from > last { 2 * last - from } else { from };
                input[(SPECTRUM - WINDOW) / 2 + at] = sharp[from as usize] * weight;
            }
            self.transform.process_with_scratch(&mut input, &mut output, &mut scratch).expect("the sizes are right");
            for (band, (first, weights)) in self.bands.iter().enumerate() {
                let power: f32 = output[*first..].iter().zip(weights).map(|(value, weight)| value.norm_sqr() * weight).sum();
                image.values[band * width + column] = ((power + 0.00001).ln() + 4.5) / 5.;
            }
        }
        image
    }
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
    fn read(model: &[u8]) -> Result<Self, Failure> {
        let mut reader = Reader(model);
        if reader.take(4)? != b"CRS1" {
            return Err("Not a model".into());
        }
        let mut steps = Vec::new();
        while !reader.0.is_empty() {
            steps.push(match reader.take(1)?[0] {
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
        Ok(Self { steps })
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
        if numbers.len() == SIZE { Ok(numbers) } else { Err("Another number of numbers".into()) }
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
                        target.iter_mut().zip(&row[right..]).for_each(|(sum, value)| *sum += weight * value);
                    } else {
                        target.iter_mut().zip(row[right..].iter().step_by(self.stride)).for_each(|(sum, value)| *sum += weight * value);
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
                        *sum += a * weights[0] + b * weights[1] + c * weights[2] + d * weights[3];
                    }
                }
                let done = self.input - fours.remainder().len();
                for (at, weight) in fours.remainder().iter().enumerate() {
                    target.iter_mut().zip(source(done + at)).for_each(|(sum, value)| *sum += weight * value);
                }
            }
        }
        out
    }
}

struct Reader<'a>(&'a [u8]);

impl<'a> Reader<'a> {
    fn take(&mut self, count: usize) -> Result<&'a [u8], Failure> {
        if self.0.len() < count {
            return Err("The model ends too early".into());
        }
        let (now, later) = self.0.split_at(count);
        self.0 = later;
        Ok(now)
    }

    fn size(&mut self) -> Result<usize, Failure> {
        Ok(self.take(2).map(|it| u16::from_le_bytes([it[0], it[1]]))?.into())
    }

    fn numbers(&mut self, count: usize) -> Result<Vec<f32>, Failure> {
        Ok(self.take(count * 2)?.chunks_exact(2).map(|it| half(u16::from_le_bytes([it[0], it[1]]))).collect())
    }
}

/// Reads a number of 16 bits.
fn half(bits: u16) -> f32 {
    let sign = if bits >> 15 == 1 { -1. } else { 1. };
    let part = f32::from(bits & 0x3ff);
    match (bits >> 10) & 0x1f {
        0 => sign * part * 2f32.powi(-24),
        31 => f32::NAN,
        exponent => sign * (1024. + part) * 2f32.powi(i32::from(exponent) - 25),
    }
}
