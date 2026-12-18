//! A Zene lejátszó natív magja.
//!
//! A mag platformfüggetlen része (könyvtár, keresés, előadók, sor, mód, állapot,
//! borítófeldolgozás) külön modulokban él; a `jni_api` csak vékony híd a Kotlin felé.

pub mod art;
pub mod jni_api;
pub mod library;
pub mod mode;
pub mod queue;
pub mod state;
