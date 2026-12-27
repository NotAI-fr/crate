//! Measures how a song sounds, for song radio. [Measuring] takes the samples as they come out of Android's
//! decoder, so that a long song never has to fit in memory, and leaves the measuring to bliss.

use std::panic::{catch_unwind, AssertUnwindSafe};

use audioadapter_buffers::direct::InterleavedSlice;
use bliss_audio::Analyzer;
use rubato::{Fft, FixedSync, Indexing, Resampler};

mod android;
mod mood;
mod reader;
mod spectrum;
pub mod style;

/// What bliss needs.
const RATE: u32 = 22050;
const CHUNK: usize = 4096;

pub type Failure = Box<dyn std::error::Error>;

pub struct Measuring {
    analyzer: Analyzer,
    /// None when the song already has the right rate.
    resampler: Option<Resampling>,
    channels: usize,
    mono: Vec<f32>,
}

impl Measuring {
    pub fn new(rate: u32, channels: usize) -> Result<Self, Failure> {
        if channels == 0 || !(4_000..=768_000).contains(&rate) {
            return Err(format!("{channels} channels at {rate} Hz").into());
        }
        Ok(Self {
            analyzer: Analyzer::new()?,
            resampler: if rate == RATE { None } else { Some(Resampling::new(rate, RATE)?) },
            channels,
            mono: Vec::new(),
        })
    }

    /// Whole frames, with the channels after each other.
    pub fn add(&mut self, samples: impl Iterator<Item = f32>) -> Result<(), Failure> {
        // The same way of mixing as bliss's own decoders.
        let scale = if self.channels == 2 { std::f32::consts::FRAC_1_SQRT_2 } else { 1. / self.channels as f32 };
        self.mono.clear();
        let mut samples = samples;
        while let Some(first) = samples.next() {
            let frame = first + samples.by_ref().take(self.channels - 1).sum::<f32>();
            self.mono.push(frame * scale);
        }
        match &mut self.resampler {
            None => self.analyzer.push(&self.mono)?,
            Some(resampler) => resampler.add(&self.mono, &mut |sound| Ok(self.analyzer.push(sound)?))?,
        }
        Ok(())
    }

    /// Fails when the song was too short to say anything about.
    pub fn finish(mut self) -> Result<Vec<f32>, Failure> {
        if let Some(resampler) = self.resampler {
            resampler.finish(&mut |sound| Ok(self.analyzer.push(sound)?))?;
        }
        let values = self.analyzer.finish()?.as_vec();
        // Silence can lead to these, and nothing can be compared with them.
        if values.iter().any(|value| !value.is_finite()) {
            return Err("Nothing to measure".into());
        }
        Ok(values)
    }
}

/// All of a sound at another rate.
fn resampled(sound: &[f32], from: u32, to: u32) -> Result<Vec<f32>, Failure> {
    if from == to {
        return Ok(sound.to_vec());
    }
    let mut all = Vec::with_capacity((sound.len() as u64 * u64::from(to) / u64::from(from)) as usize + 1);
    let mut keep = |part: &[f32]| {
        all.extend_from_slice(part);
        Ok(())
    };
    let mut resampler = Resampling::new(from, to)?;
    resampler.add(sound, &mut keep)?;
    resampler.finish(&mut keep)?;
    Ok(all)
}

type Taker<'a> = &'a mut dyn FnMut(&[f32]) -> Result<(), Failure>;

struct Resampling {
    resampler: Fft<f32>,
    /// Less than what the resampler takes at once.
    waiting: Vec<f32>,
    takes: usize,
    output: Vec<f32>,
    /// Output from before the song began comes first.
    early: usize,
    taken: usize,
    given: usize,
}

impl Resampling {
    fn new(from: u32, to: u32) -> Result<Self, Failure> {
        let resampler = Fft::new(from as usize, to as usize, CHUNK, 4, 1, FixedSync::Input)?;
        Ok(Self {
            takes: resampler.input_frames_next(),
            early: resampler.output_delay(),
            taken: 0,
            given: 0,
            output: vec![0.; resampler.output_frames_max()],
            waiting: Vec::new(),
            resampler,
        })
    }

    fn add(&mut self, mut samples: &[f32], to: Taker) -> Result<(), Failure> {
        self.taken += samples.len();
        while !samples.is_empty() {
            let (now, later) = samples.split_at(samples.len().min(self.takes - self.waiting.len()));
            self.waiting.extend_from_slice(now);
            samples = later;
            if self.waiting.len() == self.takes {
                self.pass_on(None, usize::MAX, to)?;
                self.waiting.clear();
            }
        }
        Ok(())
    }

    fn finish(mut self, to: Taker) -> Result<(), Failure> {
        // Silence after the end would count as a part of the song.
        let end = self.early + (self.resampler.resample_ratio() * self.taken as f64).ceil() as usize;
        let mut left = self.waiting.len();
        self.waiting.resize(self.takes, 0.);
        while self.given < end {
            self.pass_on(Some(left), end, to)?;
            self.waiting.fill(0.);
            left = 0;
        }
        Ok(())
    }

    fn pass_on(&mut self, only: Option<usize>, end: usize, to: Taker) -> Result<(), Failure> {
        let part = only.map(|length| Indexing {
            input_offset: 0,
            output_offset: 0,
            partial_len: Some(length),
            active_channels_mask: None,
        });
        let room = self.output.len();
        let input = InterleavedSlice::new(&self.waiting, 1, self.takes)?;
        let mut output = InterleavedSlice::new_mut(&mut self.output, 1, room)?;
        let (_, written) = self.resampler.process_into_buffer(&input, &mut output, part.as_ref())?;
        let from = self.early.saturating_sub(self.given).min(written);
        let until = (end - self.given).min(written);
        self.given += written;
        if from < until {
            to(&self.output[from..until])?;
        }
        Ok(())
    }
}

/// `sum + a * b`, in one go where every processor can do that.
#[inline(always)]
fn add_times(sum: f32, a: f32, b: f32) -> f32 {
    if cfg!(target_feature = "fma") || cfg!(target_arch = "aarch64") { a.mul_add(b, sum) } else { sum + a * b }
}

/// A fault in here must never take the whole app down.
fn guarded<T>(work: impl FnOnce() -> Result<T, Failure>) -> Option<T> {
    catch_unwind(AssertUnwindSafe(work)).ok().and_then(Result::ok)
}
