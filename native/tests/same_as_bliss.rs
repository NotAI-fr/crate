use bliss_audio::decoder::{symphonia::SymphoniaDecoder, Decoder};
use crate_sound::Measuring;

/// Something with a beat, tones and noise, so that no measurement is empty.
fn song(rate: u32, seconds: u32) -> Vec<i16> {
    let mut noise = 1u32;
    (0..rate * seconds)
        .flat_map(|at| {
            let time = at as f32 / rate as f32;
            noise = noise.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            let hiss = (noise >> 16) as f32 / 65536. - 0.5;
            let beat = (-(time * 2.1).fract() * 9.).exp();
            let note = [261.6, 329.6, 392., 523.3][(time / 1.3) as usize % 4];
            let tone = (time * note * std::f32::consts::TAU).sin();
            [tone * 0.3 + hiss * beat * 0.6, tone * 0.2 + hiss * 0.05].map(|it| (it * 32767.) as i16)
        })
        .collect()
}

fn as_wav(samples: &[i16], rate: u32) -> Vec<u8> {
    let size = samples.len() as u32 * 2;
    let mut wav = Vec::from(*b"RIFF");
    wav.extend((36 + size).to_le_bytes());
    wav.extend(*b"WAVEfmt ");
    wav.extend(16u32.to_le_bytes());
    for half in [1u16, 2] {
        wav.extend(half.to_le_bytes());
    }
    wav.extend(rate.to_le_bytes());
    wav.extend((rate * 4).to_le_bytes());
    for half in [4u16, 16] {
        wav.extend(half.to_le_bytes());
    }
    wav.extend(*b"data");
    wav.extend(size.to_le_bytes());
    wav.extend(samples.iter().flat_map(|it| it.to_le_bytes()));
    wav
}

#[test]
fn measures_what_bliss_measures() {
    for rate in [44_100, 48_000, 22_050] {
        let samples = song(rate, 30);
        let file = std::env::temp_dir().join(format!("crate-sound-{}-{rate}.wav", std::process::id()));
        std::fs::write(&file, as_wav(&samples, rate)).unwrap();
        let theirs = SymphoniaDecoder::song_from_path(&file).unwrap().analysis.as_vec();
        std::fs::remove_file(&file).unwrap();

        let mut measuring = Measuring::new(rate, 2).unwrap();
        // The sizes in which a decoder hands them over differ.
        for part in samples.chunks(2 * 1_153) {
            measuring.add(part.iter().map(|it| f32::from(*it) / 32768.)).unwrap();
        }
        let ours = measuring.finish().unwrap();
        assert_eq!(ours.len(), 23);
        for (at, (a, b)) in ours.iter().zip(&theirs).enumerate() {
            assert!((a - b).abs() < 0.01, "{rate} Hz, value {at}: {a} instead of {b}");
        }
    }
}

#[test]
fn refuses_what_cannot_be_measured() {
    assert!(Measuring::new(44_100, 0).is_err());
    assert!(Measuring::new(0, 2).is_err());
    let mut short = Measuring::new(44_100, 1).unwrap();
    short.add([0.1; 100].into_iter()).unwrap();
    assert!(short.finish().is_err());
}
