//! What `SoundReader.kt` calls. A measuring is a pointer that Kotlin keeps as a number.

use std::ptr::null_mut;

use jni_sys::{jboolean, jclass, jfloatArray, jint, jlong, jobject, JNIEnv, JNI_FALSE, JNI_TRUE};

use crate::{guarded, Measuring};

/// Returns 0 when that isn't possible.
#[no_mangle]
pub extern "system" fn Java_app_crate_player_radio_SoundMeter_start(_: *mut JNIEnv, _: jclass, rate: jint, channels: jint) -> jlong {
    guarded(|| Measuring::new(rate.try_into()?, channels.try_into()?)).map_or(0, |it| Box::into_raw(Box::new(it)) as jlong)
}

/// Reads `size` bytes from the start of a direct buffer, as 16-bit numbers or as floats.
///
/// # Safety
/// `measuring` comes from `start` and hasn't been ended.
#[no_mangle]
pub unsafe extern "system" fn Java_app_crate_player_radio_SoundMeter_add(
    env: *mut JNIEnv,
    _: jclass,
    measuring: jlong,
    buffer: jobject,
    offset: jint,
    size: jint,
    floats: jboolean,
) -> jboolean {
    let start = ((**env).GetDirectBufferAddress.unwrap())(env, buffer) as *const u8;
    let room = ((**env).GetDirectBufferCapacity.unwrap())(env, buffer);
    if start.is_null() || offset < 0 || size < 0 || offset as jlong + size as jlong > room {
        return JNI_FALSE;
    }
    let bytes = std::slice::from_raw_parts(start.add(offset as usize), size as usize);
    let measuring = &mut *(measuring as *mut Measuring);
    let done = guarded(|| {
        if floats == JNI_TRUE {
            measuring.add(bytes.chunks_exact(4).map(|it| f32::from_ne_bytes([it[0], it[1], it[2], it[3]])))
        } else {
            measuring.add(bytes.chunks_exact(2).map(|it| f32::from(i16::from_ne_bytes([it[0], it[1]])) / 32768.))
        }
    });
    if done.is_some() { JNI_TRUE } else { JNI_FALSE }
}

/// Ends the measuring, with the result or null.
///
/// # Safety
/// `measuring` comes from `start` and can't be used after this.
#[no_mangle]
pub unsafe extern "system" fn Java_app_crate_player_radio_SoundMeter_finish(env: *mut JNIEnv, _: jclass, measuring: jlong) -> jfloatArray {
    let measuring = Box::from_raw(measuring as *mut Measuring);
    let Some(values) = guarded(|| measuring.finish()) else { return null_mut() };
    let array = ((**env).NewFloatArray.unwrap())(env, values.len() as jint);
    if !array.is_null() {
        ((**env).SetFloatArrayRegion.unwrap())(env, array, 0, values.len() as jint, values.as_ptr());
    }
    array
}

/// Ends the measuring without a result.
///
/// # Safety
/// `measuring` comes from `start` and can't be used after this.
#[no_mangle]
pub unsafe extern "system" fn Java_app_crate_player_radio_SoundMeter_cancel(_: *mut JNIEnv, _: jclass, measuring: jlong) {
    let measuring = Box::from_raw(measuring as *mut Measuring);
    guarded(|| {
        drop(measuring);
        Ok(())
    });
}
