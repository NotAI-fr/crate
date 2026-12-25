//! How strong each pitch is over time, in the ways that the models were trained on.

use std::sync::Arc;

use realfft::{RealFftPlanner, RealToComplex};

pub struct Spectrum {
    transform: Arc<dyn RealToComplex<f32>>,
    window: Vec<f32>,
    size: usize,
    hop: usize,
    /// For each band the first frequency in it, and how much each one from there counts.
    bands: Vec<(usize, Vec<f32>)>,
}

impl Spectrum {
    /// `weight` says how much a frequency in Hz counts in a band.
    pub fn new(rate: u32, size: usize, hop: usize, window: Vec<f32>, bands: usize, weight: impl Fn(usize, f32) -> f32) -> Self {
        let bands = (0..bands)
            .map(|band| {
                let weight = |bin: usize| weight(band, bin as f32 * rate as f32 / size as f32);
                let bins: Vec<usize> = (0..size / 2).filter(|&bin| weight(bin) > 0.).collect();
                match (bins.first(), bins.last()) {
                    (Some(&first), Some(&last)) => (first, (first..=last).map(weight).collect()),
                    _ => (0, Vec::new()),
                }
            })
            .collect();
        Self { transform: RealFftPlanner::new().plan_fft_forward(size), window, size, hop, bands }
    }

    /// How many moments there are in so much sound.
    pub fn moments(&self, samples: usize) -> usize {
        samples / self.hop + 1
    }

    /// Hands over the band, the moment and the power there. The sound has to be longer than the window.
    pub fn of(&self, sound: &[f32], mut to: impl FnMut(usize, usize, f32)) {
        let last = sound.len() as isize - 1;
        let mut input = self.transform.make_input_vec();
        let mut output = self.transform.make_output_vec();
        let mut scratch = self.transform.make_scratch_vec();
        for moment in 0..self.moments(sound.len()) {
            input.fill(0.);
            let start = (moment * self.hop) as isize - (self.window.len() / 2) as isize;
            for (at, weight) in self.window.iter().enumerate() {
                // Beyond the ends it goes back the way it came.
                let from = (start + at as isize).abs();
                let from = if from > last { 2 * last - from } else { from };
                input[(self.size - self.window.len()) / 2 + at] = sound[from as usize] * weight;
            }
            self.transform.process_with_scratch(&mut input, &mut output, &mut scratch).expect("the sizes are right");
            for (band, (first, weights)) in self.bands.iter().enumerate() {
                let power = output[*first..].iter().zip(weights).map(|(value, weight)| value.norm_sqr() * weight).sum();
                to(band, moment, power);
            }
        }
    }
}

/// A triangle that is highest in the middle.
pub fn triangle(at: f32, left: f32, middle: f32, right: f32) -> f32 {
    ((at - left) / (middle - left)).min((right - at) / (right - middle)).max(0.)
}
