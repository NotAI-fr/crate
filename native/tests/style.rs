use crate_sound::style::{Styling, SIZE};

const MODEL: &[u8] = include_bytes!("../../app/src/main/assets/style.bin");

/// Chords with a beat, at any rate the same.
fn song(rate: u32, seconds: u32) -> Vec<f32> {
    (0..rate * seconds)
        .flat_map(|at| {
            let time = at as f32 / rate as f32;
            let beat = (-(time * 2.).fract() * 9.).exp();
            let note = [220., 330., 392., 523.3][(time / 1.3) as usize % 4];
            let tone = |times: f32| (time * note * times * std::f32::consts::TAU).sin();
            [tone(1.) * 0.3 + tone(3.) * beat * 0.3, tone(1.) * 0.2 + tone(7.) * 0.05]
        })
        .collect()
}

fn style(rate: u32) -> Vec<f32> {
    let samples = song(rate, 20);
    let mut styling = Styling::new(MODEL, rate, 2).unwrap();
    for part in samples.chunks(rate as usize * 20) {
        for some in part.chunks(2 * 1_153) {
            styling.add(some.iter().copied());
        }
        styling.end_part().unwrap();
    }
    styling.finish().unwrap()
}

/// Every 32nd number that the first original model gave for this song, run by ONNX Runtime with PyTorch's spectrogram.
const ORIGINAL: [f32; 12] = [-0.2462, -0.208, 0.1004, -0.1374, -0.2851, -0.1753, -0.2791, -0.0959, -0.1979, -0.2054, -0.2524, -0.3033];

/// Every 16th number of the second one.
const ORIGINAL_MOOD: [f32; 13] =
    [-2.8814, -1.4885, 2.6619, -3.1893, -1.7432, 3.9025, 3.576, 1.6184, -6.2819, -0.0534, -0.7143, -3.3202, -5.4245];

#[test]
fn gives_what_the_original_gives() {
    // What has to be resampled can't be quite the same.
    for (rate, close) in [(32_000, 0.02), (44_100, 0.06)] {
        let ours = style(rate);
        assert_eq!(ours.len(), SIZE);
        for (at, original) in ORIGINAL.iter().enumerate() {
            let number = ours[at * 32];
            assert!((number - original).abs() < close, "{rate} Hz, value {}: {number} instead of {original}", at * 32);
        }
        // These are ten times as large.
        for (at, original) in ORIGINAL_MOOD.iter().enumerate() {
            let number = ours[384 + at * 16];
            assert!((number - original).abs() < 0.1, "{rate} Hz, mood {}: {number} instead of {original}", at * 16);
        }
    }
}

#[test]
fn refuses_what_has_no_style() {
    assert!(Styling::new(b"CRS2\x09", 44_100, 2).is_err());
    assert!(Styling::new(&MODEL[..5000], 44_100, 2).is_err());
    assert!(Styling::new(MODEL, 44_100, 0).is_err());
    let mut short = Styling::new(MODEL, 44_100, 2).unwrap();
    assert!(short.add(song(44_100, 5).into_iter()));
    short.end_part().unwrap();
    assert!(short.finish().is_err());
}
