use image::codecs::jpeg::JpegEncoder;
use image::imageops::FilterType;
use image::DynamicImage;
use std::io::Cursor;

/// A dal ID3v2 tagjéből kiolvassa az első beágyazott képet, majd a megjelenítési
/// méretre (a hosszabb oldal `target_px`) kicsinyíti és JPEG-ként adja vissza.
/// Üres eredményt ad, ha nincs kép vagy nem olvasható.
pub fn cover_from_id3(tag_bytes: &[u8], target_px: u32) -> Vec<u8> {
    if tag_bytes.is_empty() {
        return Vec::new();
    }
    let tag = match id3::Tag::read_from2(Cursor::new(tag_bytes)) {
        Ok(tag) => tag,
        Err(_) => return Vec::new(),
    };
    let picture = match tag.pictures().find(|picture| !picture.data.is_empty()) {
        Some(picture) => picture,
        None => return Vec::new(),
    };
    match image::load_from_memory(&picture.data) {
        Ok(image) => encode_scaled(&image, target_px),
        Err(_) => Vec::new(),
    }
}

/// Tetszőleges képbájtok (pl. albumart tartalék) dekódolása, kicsinyítése és
/// JPEG-ként való visszaadása.
pub fn decode_scaled(image_bytes: &[u8], target_px: u32) -> Vec<u8> {
    if image_bytes.is_empty() {
        return Vec::new();
    }
    match image::load_from_memory(image_bytes) {
        Ok(image) => encode_scaled(&image, target_px),
        Err(_) => Vec::new(),
    }
}

fn encode_scaled(image: &DynamicImage, target_px: u32) -> Vec<u8> {
    let (width, height) = (image.width(), image.height());
    if width == 0 || height == 0 {
        return Vec::new();
    }

    let longest = width.max(height);
    let resized;
    let source: &DynamicImage = if target_px > 0 && longest > target_px {
        let scale = target_px as f32 / longest as f32;
        let new_width = ((width as f32 * scale).round() as u32).max(1);
        let new_height = ((height as f32 * scale).round() as u32).max(1);
        resized = image.resize_exact(new_width, new_height, FilterType::CatmullRom);
        &resized
    } else {
        image
    };

    let rgb = source.to_rgb8();
    let mut out = Vec::new();
    let mut encoder = JpegEncoder::new_with_quality(&mut out, 88);
    if encoder.encode_image(&rgb).is_err() {
        return Vec::new();
    }
    out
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

        let jpeg = decode_scaled(&png, 50);
        assert!(!jpeg.is_empty());
        let decoded = image::load_from_memory(&jpeg).unwrap();
        assert_eq!((decoded.width(), decoded.height()), (50, 25));
    }

    #[test]
    fn invalid_bytes_return_empty() {
        assert!(decode_scaled(&[1, 2, 3], 100).is_empty());
        assert!(cover_from_id3(&[1, 2, 3], 100).is_empty());
    }
}
