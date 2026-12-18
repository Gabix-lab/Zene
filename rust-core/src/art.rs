use image::imageops;
use image::{DynamicImage, RgbImage};
use std::io::Cursor;

/// Egy kicsinyített kép nyers RGBA pixelekkel. A `jni_api` ebből készít
/// 8 bájtos fejlécet (szélesség, magasság little-endian) + RGBA törzset,
/// amit a Kotlin-oldal közvetlenül Bitmapbe másol (nincs JPEG-kör).
#[derive(Debug, Default)]
pub struct DecodedImage {
    pub width: u32,
    pub height: u32,
    pub rgba: Vec<u8>,
}

impl DecodedImage {
    pub fn empty() -> Self {
        Self::default()
    }

    pub fn is_empty(&self) -> bool {
        self.width == 0 || self.height == 0 || self.rgba.is_empty()
    }
}

/// A dal ID3v2 tagjéből kiolvassa az első beágyazott képet, majd a megjelenítési
/// méretre (a hosszabb oldal `target_px`) kicsinyíti. Üres eredményt ad, ha nincs
/// kép vagy nem olvasható.
pub fn cover_from_id3(tag_bytes: &[u8], target_px: u32) -> DecodedImage {
    if tag_bytes.is_empty() {
        return DecodedImage::empty();
    }
    let tag = match id3::Tag::read_from2(Cursor::new(tag_bytes)) {
        Ok(tag) => tag,
        Err(_) => return DecodedImage::empty(),
    };
    let picture = match tag.pictures().find(|picture| !picture.data.is_empty()) {
        Some(picture) => picture,
        None => return DecodedImage::empty(),
    };
    match image::load_from_memory(&picture.data) {
        Ok(image) => scale_to_rgba(&image, target_px),
        Err(_) => DecodedImage::empty(),
    }
}

/// Tetszőleges képbájtok (pl. albumart tartalék) dekódolása és kicsinyítése.
pub fn decode_scaled(image_bytes: &[u8], target_px: u32) -> DecodedImage {
    if image_bytes.is_empty() {
        return DecodedImage::empty();
    }
    match image::load_from_memory(image_bytes) {
        Ok(image) => scale_to_rgba(&image, target_px),
        Err(_) => DecodedImage::empty(),
    }
}

fn scale_to_rgba(image: &DynamicImage, target_px: u32) -> DecodedImage {
    let (width, height) = (image.width(), image.height());
    if width == 0 || height == 0 {
        return DecodedImage::empty();
    }

    // A kicsinyítést a gyors, egész alapú box-mintavételezés végzi (`thumbnail`),
    // ami lefelé skálázásnál gyakorlatilag ugyanolyan jó, mint egy drága
    // konvolúciós szűrő, viszont töredék idő alatt fut a telefonon.
    let rgb = image.to_rgb8();
    let longest = width.max(height);

    let resized;
    let pixels: &RgbImage = if target_px > 0 && longest > target_px {
        let scale = target_px as f32 / longest as f32;
        let new_width = ((width as f32 * scale).round() as u32).max(1);
        let new_height = ((height as f32 * scale).round() as u32).max(1);
        resized = imageops::thumbnail(&rgb, new_width, new_height);
        &resized
    } else {
        &rgb
    };

    let (out_width, out_height) = pixels.dimensions();
    let mut rgba = Vec::with_capacity((out_width as usize) * (out_height as usize) * 4);
    for pixel in pixels.pixels() {
        rgba.extend_from_slice(&[pixel[0], pixel[1], pixel[2], 255]);
    }
    DecodedImage {
        width: out_width,
        height: out_height,
        rgba,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn decode_scaled_shrinks_to_target_longest_side() {
        let mut source = image::RgbImage::new(200, 100);
        for (x, y, pixel) in source.enumerate_pixels_mut() {
            *pixel = image::Rgb([(x % 256) as u8, (y % 256) as u8, 120]);
        }
        let mut png = Vec::new();
        image::DynamicImage::ImageRgb8(source)
            .write_to(&mut Cursor::new(&mut png), image::ImageFormat::Png)
            .unwrap();

        let decoded = decode_scaled(&png, 50);
        assert!(!decoded.is_empty());
        assert_eq!((decoded.width, decoded.height), (50, 25));
        assert_eq!(decoded.rgba.len(), 50 * 25 * 4);
        assert_eq!(decoded.rgba[2], 120);
        assert_eq!(decoded.rgba[3], 255);
    }

    #[test]
    fn invalid_bytes_return_empty() {
        assert!(decode_scaled(&[1, 2, 3], 100).is_empty());
        assert!(cover_from_id3(&[1, 2, 3], 100).is_empty());
    }
}
