//! What `SoundReader.kt` calls. A measuring is a pointer that Kotlin keeps as a number.

use std::ptr::null_mut;

use jni_sys::{jboolean, jclass, jfloatArray, jint, jlong, jobject, JNIEnv, JNI_FALSE, JNI_TRUE};

use crate::style::Styling;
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
    let Some(bytes) = bytes_of(env, buffer, offset, size) else { return JNI_FALSE };
    let measuring = &mut *(measuring as *mut Measuring);
    let done = guarded(|| {
        if floats == JNI_TRUE {
            measuring.add(floats_in(bytes))
        } else {
            measuring.add(shorts_in(bytes))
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
    match guarded(|| measuring.finish()) {
        Some(values) => array_of(env, &values),
        None => null_mut(),
    }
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

/// Reads the model from a direct buffer. Returns 0 when that isn't possible.
///
/// # Safety
/// `model` is a direct buffer.
#[no_mangle]
pub unsafe extern "system" fn Java_app_crate_player_radio_StyleMeter_start(
    env: *mut JNIEnv,
    _: jclass,
    model: jobject,
    size: jint,
    rate: jint,
    channels: jint,
) -> jlong {
    let Some(model) = bytes_of(env, model, 0, size) else { return 0 };
    guarded(|| Styling::new(model, rate.try_into()?, channels.try_into()?)).map_or(0, |it| Box::into_raw(Box::new(it)) as jlong)
}

/// Like the one of `SoundMeter`. Returns 1 when the part needs more, 0 when it is complete, and -1 when it failed.
///
/// # Safety
/// `styling` comes from `start` and hasn't been ended.
#[no_mangle]
pub unsafe extern "system" fn Java_app_crate_player_radio_StyleMeter_add(
    env: *mut JNIEnv,
    _: jclass,
    styling: jlong,
    buffer: jobject,
    offset: jint,
    size: jint,
    floats: jboolean,
) -> jint {
    let Some(bytes) = bytes_of(env, buffer, offset, size) else { return -1 };
    let styling = &mut *(styling as *mut Styling);
    guarded(|| Ok(if floats == JNI_TRUE { styling.add(floats_in(bytes)) } else { styling.add(shorts_in(bytes)) })).map_or(-1, jint::from)
}

/// Works out the style of the part. That is where the time goes.
///
/// # Safety
/// `styling` comes from `start` and hasn't been ended.
#[no_mangle]
pub unsafe extern "system" fn Java_app_crate_player_radio_StyleMeter_endPart(_: *mut JNIEnv, _: jclass, styling: jlong) -> jboolean {
    let styling = &mut *(styling as *mut Styling);
    if guarded(|| styling.end_part()).is_some() { JNI_TRUE } else { JNI_FALSE }
}

/// Ends it, with the result or null.
///
/// # Safety
/// `styling` comes from `start` and can't be used after this.
#[no_mangle]
pub unsafe extern "system" fn Java_app_crate_player_radio_StyleMeter_finish(env: *mut JNIEnv, _: jclass, styling: jlong) -> jfloatArray {
    let styling = Box::from_raw(styling as *mut Styling);
    match guarded(|| styling.finish()) {
        Some(values) => array_of(env, &values),
        None => null_mut(),
    }
}

/// Ends it without a result.
///
/// # Safety
/// `styling` comes from `start` and can't be used after this.
#[no_mangle]
pub unsafe extern "system" fn Java_app_crate_player_radio_StyleMeter_cancel(_: *mut JNIEnv, _: jclass, styling: jlong) {
    drop(Box::from_raw(styling as *mut Styling));
}

unsafe fn bytes_of<'a>(env: *mut JNIEnv, buffer: jobject, offset: jint, size: jint) -> Option<&'a [u8]> {
    let start = ((**env).GetDirectBufferAddress.unwrap())(env, buffer) as *const u8;
    let room = ((**env).GetDirectBufferCapacity.unwrap())(env, buffer);
    if start.is_null() || offset < 0 || size < 0 || offset as jlong + size as jlong > room {
        return None;
    }
    Some(std::slice::from_raw_parts(start.add(offset as usize), size as usize))
}

fn floats_in(bytes: &[u8]) -> impl Iterator<Item = f32> + '_ {
    bytes.chunks_exact(4).map(|it| f32::from_ne_bytes([it[0], it[1], it[2], it[3]]))
}

fn shorts_in(bytes: &[u8]) -> impl Iterator<Item = f32> + '_ {
    bytes.chunks_exact(2).map(|it| f32::from(i16::from_ne_bytes([it[0], it[1]])) / 32768.)
}

unsafe fn array_of(env: *mut JNIEnv, values: &[f32]) -> jfloatArray {
    let array = ((**env).NewFloatArray.unwrap())(env, values.len() as jint);
    if !array.is_null() {
        ((**env).SetFloatArrayRegion.unwrap())(env, array, 0, values.len() as jint, values.as_ptr());
    }
    array
}
