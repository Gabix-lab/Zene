//! JNI belépési pontok a `me.Gabix.zene.RustCore` Kotlin objektum felé.
//! Minden függvény vékony: a tényleges logika a többi modulban van.

use crate::art;
use crate::library::{Library, Song};
use crate::mode::PlaybackMode;
use crate::queue;
use crate::state::PlaybackState;

use jni::objects::{JByteArray, JObject, JString};
use jni::sys::{jboolean, jbyteArray, jfloat, jint, jlong, jstring};
use jni::JNIEnv;
use std::sync::{Mutex, OnceLock};

struct Core {
    library: Library,
    mode: PlaybackMode,
    state: PlaybackState,
}

impl Default for Core {
    fn default() -> Self {
        Self {
            library: Library::new(),
            mode: PlaybackMode::RepeatAll,
            state: PlaybackState::default(),
        }
    }
}

static CORE: OnceLock<Mutex<Core>> = OnceLock::new();

fn core() -> &'static Mutex<Core> {
    CORE.get_or_init(|| Mutex::new(Core::default()))
}

fn lock_core() -> std::sync::MutexGuard<'static, Core> {
    core().lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn read_string(env: &mut JNIEnv<'_>, input: &JString<'_>) -> String {
    env.get_string(input)
        .map(|value| value.into())
        .unwrap_or_default()
}

fn write_string(env: &mut JNIEnv<'_>, value: String) -> jstring {
    env.new_string(value)
        .map(|string| string.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn read_bytes(env: &mut JNIEnv<'_>, input: &JByteArray<'_>) -> Vec<u8> {
    env.convert_byte_array(input)
        .map(|bytes| bytes.into_iter().map(|byte| byte as u8).collect())
        .unwrap_or_default()
}

fn write_bytes(env: &mut JNIEnv<'_>, bytes: &[u8]) -> jbyteArray {
    env.byte_array_from_slice(bytes)
        .map(|array| array.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

/// Kép átadása a Kotlin-oldalnak: 8 bájt fejléc (szélesség, magasság
/// little-endian) + RGBA pixelek. Üres kép esetén üres tömböt adunk.
fn write_image(env: &mut JNIEnv<'_>, image: art::DecodedImage) -> jbyteArray {
    if image.is_empty() {
        return write_bytes(env, &[]);
    }
    let mut out = Vec::with_capacity(8 + image.rgba.len());
    out.extend_from_slice(&image.width.to_le_bytes());
    out.extend_from_slice(&image.height.to_le_bytes());
    out.extend_from_slice(&image.rgba);
    write_bytes(env, &out)
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeSetLibrary(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    json: JString<'_>,
) {
    let payload = read_string(&mut env, &json);
    let songs: Vec<Song> = serde_json::from_str(&payload).unwrap_or_default();
    let mut core = lock_core();
    core.library.replace(songs);
    core.state.set_current_track(-1);
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeSearchSongs(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    query: JString<'_>,
) -> jstring {
    let query = read_string(&mut env, &query);
    let songs = lock_core().library.search(&query);
    write_string(&mut env, serde_json::to_string(&songs).unwrap_or_else(|_| "[]".into()))
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeArtists(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    query: JString<'_>,
) -> jstring {
    let query = read_string(&mut env, &query);
    let artists = lock_core().library.artists(&query);
    write_string(
        &mut env,
        serde_json::to_string(&artists).unwrap_or_else(|_| "[]".into()),
    )
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeArtistSongs(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    name: JString<'_>,
) -> jstring {
    let name = read_string(&mut env, &name);
    let songs = lock_core().library.artist_songs(&name);
    write_string(&mut env, serde_json::to_string(&songs).unwrap_or_else(|_| "[]".into()))
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeBuildQueue(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    songs_json: JString<'_>,
    selected_id: jlong,
) -> jstring {
    let payload = read_string(&mut env, &songs_json);
    let songs: Vec<Song> = serde_json::from_str(&payload).unwrap_or_default();
    let result = queue::build_queue(songs, selected_id as i64);
    write_string(
        &mut env,
        serde_json::to_string(&result).unwrap_or_else(|_| "{}".into()),
    )
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeCycleMode(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jint {
    let mut core = lock_core();
    core.mode = core.mode.next();
    core.mode.code()
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeCurrentMode(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jint {
    lock_core().mode.code()
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeSyncMode(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
    repeat_one: jboolean,
    shuffle_enabled: jboolean,
) {
    let mut core = lock_core();
    core.mode = PlaybackMode::from_flags(repeat_one != 0, shuffle_enabled != 0);
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeUpdatePlayback(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
    playing: jboolean,
    position_ms: jlong,
    duration_ms: jlong,
    volume: jfloat,
) {
    lock_core().state.update(
        playing != 0,
        position_ms as i64,
        duration_ms as i64,
        volume,
    );
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeSetCurrentTrack(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
    id: jlong,
) {
    lock_core().state.set_current_track(id as i64);
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeCurrentTrackId(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jlong {
    lock_core().state.current_track_id as jlong
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeIsPlaying(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jboolean {
    if lock_core().state.is_playing { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativePlaybackState(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jstring {
    let json = {
        let core = lock_core();
        serde_json::to_string(&core.state).unwrap_or_else(|_| "{}".into())
    };
    write_string(&mut env, json)
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeDecodeCover(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    id3_tag: JByteArray<'_>,
    target_px: jint,
) -> jbyteArray {
    let bytes = read_bytes(&mut env, &id3_tag);
    let result = art::cover_from_id3(&bytes, target_px.max(0) as u32);
    write_image(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_me_Gabix_zene_RustCore_nativeDecodeImage(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    image_bytes: JByteArray<'_>,
    target_px: jint,
) -> jbyteArray {
    let bytes = read_bytes(&mut env, &image_bytes);
    let result = art::decode_scaled(&bytes, target_px.max(0) as u32);
    write_image(&mut env, result)
}
