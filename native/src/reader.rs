//! Reads `style.bin`, which `model.py` made.

use crate::Failure;

pub struct Reader<'a>(pub &'a [u8]);

impl<'a> Reader<'a> {
    pub fn take(&mut self, count: usize) -> Result<&'a [u8], Failure> {
        if self.0.len() < count {
            return Err("The model ends too early".into());
        }
        let (now, later) = self.0.split_at(count);
        self.0 = later;
        Ok(now)
    }

    pub fn size(&mut self) -> Result<usize, Failure> {
        Ok(self.take(2).map(|it| u16::from_le_bytes([it[0], it[1]]))?.into())
    }

    pub fn wide(&mut self) -> Result<f32, Failure> {
        Ok(self.take(4).map(|it| f32::from_le_bytes([it[0], it[1], it[2], it[3]]))?)
    }

    pub fn numbers(&mut self, count: usize) -> Result<Vec<f32>, Failure> {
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
