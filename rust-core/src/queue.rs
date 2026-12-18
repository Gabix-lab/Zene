use crate::library::Song;
use serde::Serialize;

/// Egy lejátszási sor elkészített állapota: a sorrend és a kiválasztott dal helye.
#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct QueueResult {
    pub songs: Vec<Song>,
    pub start_index: usize,
}

/// Lejátszási sor összeállítása a megadott listából és a kiválasztott dalból.
/// Ha a dal nincs a listában, az elejéről indulunk.
pub fn build_queue(songs: Vec<Song>, selected_id: i64) -> QueueResult {
    let start_index = songs
        .iter()
        .position(|song| song.id == selected_id)
        .unwrap_or(0);
    QueueResult { songs, start_index }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn song(id: i64) -> Song {
        Song {
            id,
            title: format!("Song {id}"),
            artist: "Artist".to_string(),
            album_id: -1,
            duration: 1000,
            uri: format!("content://media/external/audio/media/{id}"),
        }
    }

    #[test]
    fn start_index_points_to_selected_song() {
        let result = build_queue(vec![song(10), song(20), song(30)], 20);
        assert_eq!(result.start_index, 1);
        assert_eq!(result.songs.len(), 3);
        assert_eq!(result.songs[0].id, 10);
    }

    #[test]
    fn missing_song_starts_at_beginning() {
        let result = build_queue(vec![song(10), song(20)], 99);
        assert_eq!(result.start_index, 0);
    }
}
