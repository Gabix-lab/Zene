use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

/// Egy dal a zenekönyvtárban. A mezőnevek a Kotlin-oldali JSON-nal egyeznek.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Song {
    pub id: i64,
    pub title: String,
    pub artist: String,
    pub album_id: i64,
    pub duration: i64,
    pub uri: String,
}

/// Egy előadó és a hozzá tartozó dalok száma.
#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
pub struct ArtistEntry {
    pub name: String,
    pub count: usize,
}

/// A zenekönyvtár: a dalok egyetlen igazságforrása.
#[derive(Debug, Default)]
pub struct Library {
    songs: Vec<Song>,
}

impl Library {
    pub fn new() -> Self {
        Self { songs: Vec::new() }
    }

    pub fn replace(&mut self, songs: Vec<Song>) {
        self.songs = songs;
    }

    pub fn songs(&self) -> &[Song] {
        &self.songs
    }

    /// Keresés cím vagy előadó alapján, kis/nagybetűtől függetlenül.
    /// Üres keresésre az összes dal visszajön az eredeti sorrendben.
    pub fn search(&self, query: &str) -> Vec<Song> {
        if query.trim().is_empty() {
            return self.songs.clone();
        }
        let needle = query.to_lowercase();
        self.songs
            .iter()
            .filter(|song| {
                song.title.to_lowercase().contains(&needle)
                    || song.artist.to_lowercase().contains(&needle)
            })
            .cloned()
            .collect()
    }

    /// Előadók ABC-sorrendben, a dalok számaival. Az előadónevek szétválasztása
    /// (feat., ft., &, /, vessző) itt történik, hogy a felület ne tudjon róla.
    pub fn artists(&self, query: &str) -> Vec<ArtistEntry> {
        let mut counts: BTreeMap<String, usize> = BTreeMap::new();
        for song in &self.songs {
            for artist in split_artists(&song.artist) {
                *counts.entry(artist).or_insert(0) += 1;
            }
        }

        let needle = query.trim().to_lowercase();
        counts
            .into_iter()
            .filter(|(name, _)| needle.is_empty() || name.to_lowercase().contains(&needle))
            .map(|(name, count)| ArtistEntry { name, count })
            .collect()
    }

    /// Egy adott előadó összes dala a könyvtár sorrendjében.
    pub fn artist_songs(&self, name: &str) -> Vec<Song> {
        self.songs
            .iter()
            .filter(|song| split_artists(&song.artist).iter().any(|a| a == name))
            .cloned()
            .collect()
    }
}

/// Előadónevek szétválasztása a korábbi felületi logikával egyezően:
/// `,`, `&`, `/`, valamint a `feat.` / `ft.` kötőszavak (opcionális ponttal).
pub fn split_artists(artist: &str) -> Vec<String> {
    let chars: Vec<char> = artist.chars().collect();
    let mut parts: Vec<String> = Vec::new();
    let mut current = String::new();
    let mut i = 0;

    while i < chars.len() {
        let c = chars[i];

        if c == ',' || c == '&' || c == '/' {
            parts.push(std::mem::take(&mut current));
            i += 1;
            continue;
        }

        if c.is_whitespace() {
            if let Some(next) = match_feat_ft(&chars, i) {
                parts.push(std::mem::take(&mut current));
                i = next;
                continue;
            }
        }

        current.push(c);
        i += 1;
    }
    parts.push(current);

    let mut result: Vec<String> = parts
        .into_iter()
        .map(|part| part.trim().to_string())
        .filter(|part| !part.is_empty())
        .filter(|part| {
            let lower = part.to_lowercase();
            lower != "unknown" && lower != "<unknown>" && lower != "ismeretlen előadó"
        })
        .collect();

    if result.is_empty() {
        result.push("Ismeretlen előadó".to_string());
    }
    result
}

/// Ha a `start` pozíciónál `\s+feat\.?\s+` vagy `\s+ft\.?\s+` kezdődik,
/// visszaadja a kötőszó utáni név első karakterének indexét.
fn match_feat_ft(chars: &[char], start: usize) -> Option<usize> {
    let mut i = start;
    while i < chars.len() && chars[i].is_whitespace() {
        i += 1;
    }

    let keyword: String = chars[i..].iter().take(4).collect::<String>().to_lowercase();
    let keyword_len = if keyword.starts_with("feat") {
        4
    } else if keyword.starts_with("ft") {
        2
    } else {
        return None;
    };
    i += keyword_len;

    if i < chars.len() && chars[i] == '.' {
        i += 1;
    }

    let space_start = i;
    while i < chars.len() && chars[i].is_whitespace() {
        i += 1;
    }
    if i == space_start || i >= chars.len() {
        return None;
    }
    Some(i)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn song(id: i64, title: &str, artist: &str) -> Song {
        Song {
            id,
            title: title.to_string(),
            artist: artist.to_string(),
            album_id: 1,
            duration: 1000,
            uri: format!("content://media/external/audio/media/{id}"),
        }
    }

    #[test]
    fn split_artists_handles_separators() {
        assert_eq!(
            split_artists("AZAHRIAH X DESH"),
            vec!["AZAHRIAH X DESH".to_string()]
        );
        assert_eq!(
            split_artists("DESH feat. Azahriah, Bruno"),
            vec!["DESH".to_string(), "Azahriah".to_string(), "Bruno".to_string()]
        );
        assert_eq!(
            split_artists("A & B / C ft. D"),
            vec!["A".to_string(), "B".to_string(), "C".to_string(), "D".to_string()]
        );
    }

    #[test]
    fn split_artists_falls_back_to_unknown() {
        assert_eq!(split_artists(""), vec!["Ismeretlen előadó".to_string()]);
        assert_eq!(
            split_artists("<unknown>"),
            vec!["Ismeretlen előadó".to_string()]
        );
    }

    #[test]
    fn search_matches_title_and_artist_case_insensitively() {
        let mut lib = Library::new();
        lib.replace(vec![
            song(1, "Kicsi Juanita", "DESH"),
            song(2, "7 rings", "Ariana Grande"),
        ]);
        assert_eq!(lib.search("ring").len(), 1);
        assert_eq!(lib.search("ring")[0].id, 2);
        assert_eq!(lib.search("desh").len(), 1);
        assert_eq!(lib.search("  ").len(), 2);
        assert!(lib.search("nincs ilyen").is_empty());
    }

    #[test]
    fn artists_are_grouped_sorted_and_counted() {
        let mut lib = Library::new();
        lib.replace(vec![
            song(1, "a", "DESH feat. Bruno"),
            song(2, "b", "DESH"),
            song(3, "c", "Ariana Grande"),
        ]);
        let artists = lib.artists("");
        assert_eq!(
            artists,
            vec![
                ArtistEntry { name: "Ariana Grande".to_string(), count: 1 },
                ArtistEntry { name: "Bruno".to_string(), count: 1 },
                ArtistEntry { name: "DESH".to_string(), count: 2 },
            ]
        );
        assert_eq!(lib.artists("des").len(), 1);
        assert_eq!(lib.artist_songs("DESH").len(), 2);
        assert!(lib.artist_songs("Nincs").is_empty());
    }
}
