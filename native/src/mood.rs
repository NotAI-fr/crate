//! The second model: MusiCNN, which others have trained on the tags that listeners give to songs, such as moods and
//! voices. Its first filters each look at a range of pitches for a moment (timbre) or at one pitch for longer
//! (rhythm), and the later ones at how those follow each other. See `model.py` for where it comes from.

use std::f32::consts::PI;

use crate::add_times;
use crate::reader::Reader;
use crate::spectrum::{triangle, Spectrum};
use crate::Failure;

pub const RATE: u32 = 16_000;

/// How many numbers there are.
pub const SIZE: usize = 200;

const BANDS: usize = 96;
const HOP: usize = 256;
const WINDOW: usize = 512;

/// About three seconds.
const MOMENTS: usize = 187;

/// The filters go over this many moments at once, and work on so many filters side by side.
const STEP: usize = 8;
const SIDE_BY_SIDE: usize = 4;

/// Enough for whole steps.
const WIDTH: usize = MOMENTS.next_multiple_of(STEP);

/// How many filters there are of each kind, over how many moments and how many bands.
const FIRST: [(usize, usize, usize); 5] = [(204, 7, 38), (204, 7, 67), (51, 128, 1), (51, 64, 1), (51, 32, 1)];
const FOUND: usize = 204 + 204 + 3 * 51;
const LATER: usize = 64;
const LATER_LENGTH: usize = 7;
const ALL: usize = FOUND + 3 * LATER;

pub struct Mood {
    spectrum: Spectrum,
    start: (f32, f32),
    first: Vec<Filters>,
    later: Vec<Filters>,
    /// What the last step adds up.
    last: Vec<f32>,
    bias: Vec<f32>,
}

/// Filters that go over a picture, with what comes after them.
struct Filters {
    count: usize,
    length: usize,
    /// How many rows of the picture they look at.
    rows: usize,
    /// For every four filters: the numbers of those four for each point, then of the next point.
    weights: Vec<f32>,
    bias: Vec<f32>,
    /// Each filter's results are multiplied by the first and then the second is added.
    even: Vec<(f32, f32)>,
}

impl Mood {
    pub fn read(reader: &mut Reader) -> Result<Self, Failure> {
        let start = (reader.wide()?, reader.wide()?);
        let first = FIRST.iter().map(|&(count, length, rows)| Filters::read(reader, count, length, rows)).collect::<Result<_, _>>()?;
        let later = [FOUND, LATER, LATER].iter().map(|&rows| Filters::read(reader, LATER, LATER_LENGTH, rows)).collect::<Result<_, _>>()?;
        let last = reader.numbers(SIZE * ALL * 2)?;
        let bias = reader.numbers(SIZE)?;
        let window = (0..WINDOW).map(|at| 0.5 - 0.5 * (2. * PI * at as f32 / WINDOW as f32).cos()).collect();
        let step = steps(RATE as f32 / 2.) / (BANDS + 1) as f32;
        let edge = |band: usize| frequency(band as f32 * step);
        let spectrum = Spectrum::new(RATE, WINDOW, HOP, window, BANDS, |band, at| {
            let (left, middle, right) = (edge(band), edge(band + 1), edge(band + 2));
            triangle(at, left, middle, right) * 2. / (right - left)
        });
        Ok(Self { spectrum, start, first, later, last, bias })
    }

    /// The average over the sound. It has to be longer than one picture.
    pub fn of(&self, sound: &[f32]) -> Result<Vec<f32>, Failure> {
        let mut parts = vec![[0f32; MOMENTS * BANDS]; self.spectrum.moments(sound.len()) / MOMENTS];
        if parts.is_empty() {
            return Err("Too short".into());
        }
        let (scale, shift) = self.start;
        self.spectrum.of(sound, |band, moment, power| {
            if let Some(part) = parts.get_mut(moment / MOMENTS) {
                part[band * MOMENTS + moment % MOMENTS] = (1. + 10_000. * power).log10() * scale + shift;
            }
        });
        let mut sum = vec![0.; SIZE];
        for part in &parts {
            sum.iter_mut().zip(self.run(part)).for_each(|(sum, number)| *sum += number);
        }
        sum.iter_mut().for_each(|sum| *sum /= parts.len() as f32);
        Ok(sum)
    }

    fn run(&self, picture: &[f32]) -> Vec<f32> {
        let mut all = Vec::with_capacity(ALL * MOMENTS);
        for filters in &self.first {
            all.extend(filters.highest(picture));
        }
        let mut now: Vec<f32> = Vec::new();
        for filters in &self.later {
            let next = filters.highest(if now.is_empty() { &all[..FOUND * MOMENTS] } else { &now });
            now = if now.is_empty() { next } else { now.iter().zip(next).map(|(before, new)| before + new).collect() };
            all.extend_from_slice(&now);
        }
        let highest = all.chunks_exact(MOMENTS).map(|row| row.iter().copied().fold(f32::MIN, f32::max));
        let average = all.chunks_exact(MOMENTS).map(|row| row.iter().sum::<f32>() / MOMENTS as f32);
        let both: Vec<f32> = highest.chain(average).collect();
        let rows = self.last.chunks_exact(both.len()).zip(&self.bias);
        rows.map(|(row, bias)| bias + row.iter().zip(&both).map(|(a, b)| a * b).sum::<f32>()).collect()
    }
}

impl Filters {
    fn read(reader: &mut Reader, count: usize, length: usize, rows: usize) -> Result<Self, Failure> {
        let points = length * rows;
        let numbers = reader.numbers(count * points)?;
        let mut weights = vec![0.; count.next_multiple_of(SIDE_BY_SIDE) * points];
        for (at, number) in numbers.into_iter().enumerate() {
            let (filter, point) = (at / points, at % points);
            weights[filter / SIDE_BY_SIDE * SIDE_BY_SIDE * points + point * SIDE_BY_SIDE + filter % SIDE_BY_SIDE] = number;
        }
        let bias = reader.numbers(count)?;
        let even = reader.numbers(count)?.into_iter().zip(reader.numbers(count)?).collect();
        Ok(Self { count, length, rows, weights, bias, even })
    }

    /// For each filter and moment the highest result, wherever in the picture that is from top to bottom.
    fn highest(&self, picture: &[f32]) -> Vec<f32> {
        let height = picture.len() / MOMENTS;
        // With empty space at both ends, so that the filters also fit there.
        let width = WIDTH + self.length;
        let before = (self.length - 1) / 2;
        let mut wide = vec![0.; height * width];
        for (row, wide) in picture.chunks_exact(MOMENTS).zip(wide.chunks_exact_mut(width)) {
            wide[before..before + MOMENTS].copy_from_slice(row);
        }
        let points: Vec<usize> = (0..self.rows * self.length).map(|at| at / self.length * width + at % self.length).collect();
        let mut out = vec![f32::MIN; self.count * MOMENTS];
        for (group, rows) in out.chunks_mut(SIDE_BY_SIDE * MOMENTS).enumerate() {
            let first = group * SIDE_BY_SIDE;
            let weights = &self.weights[first * points.len()..][..SIDE_BY_SIDE * points.len()];
            for top in 0..=height - self.rows {
                for start in (0..MOMENTS).step_by(STEP) {
                    let sums = add_up(&wide[top * width + start..], &points, weights);
                    for (row, (sums, filter)) in rows.chunks_exact_mut(MOMENTS).zip(sums.iter().zip(first..)) {
                        let (bias, (scale, shift)) = (self.bias[filter], self.even[filter]);
                        for (highest, sum) in row[start..].iter_mut().zip(sums) {
                            *highest = highest.max((sum + bias).max(0.) * scale + shift);
                        }
                    }
                }
            }
        }
        out
    }
}

/// Four filters at eight moments. Nearly all of the time goes into this, so it is made to stay within the registers.
#[inline(never)]
fn add_up(picture: &[f32], points: &[usize], weights: &[f32]) -> [[f32; STEP]; SIDE_BY_SIDE] {
    let mut sums = [[0f32; STEP]; SIDE_BY_SIDE];
    for (&point, weights) in points.iter().zip(weights.chunks_exact(SIDE_BY_SIDE)) {
        let values: &[f32; STEP] = picture[point..point + STEP].try_into().expect("it is that long");
        for (sums, &weight) in sums.iter_mut().zip(weights) {
            for (sum, value) in sums.iter_mut().zip(values) {
                *sum = add_times(*sum, *value, weight);
            }
        }
    }
    sums
}

/// Slaney's scale for pitch: even up to 1000 Hz, and from there on each step is the same number of times higher.
fn steps(frequency: f32) -> f32 {
    if frequency < 1000. { frequency * 3. / 200. } else { 15. + (frequency / 1000.).ln() * 27. / 6.4f32.ln() }
}

fn frequency(steps: f32) -> f32 {
    if steps < 15. { steps * 200. / 3. } else { 1000. * ((steps - 15.) * 6.4f32.ln() / 27.).exp() }
}
