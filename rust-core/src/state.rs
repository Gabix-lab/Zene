use serde::Serialize;

/// A lejátszás pillanatnyi állapota a magban. A Kotlin-oldal eseményei frissítik,
/// a felület innen olvashatja vissza az aktuális dalt és a lejátszás tényét.
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackState {
    pub current_track_id: i64,
    pub is_playing: bool,
    pub position_ms: i64,
    pub duration_ms: i64,
    pub volume: f32,
}

impl Default for PlaybackState {
    fn default() -> Self {
        Self {
            current_track_id: -1,
            is_playing: false,
            position_ms: 0,
            duration_ms: 0,
            volume: 1.0,
        }
    }
}

impl PlaybackState {
    pub fn update(
        &mut self,
        playing: bool,
        position_ms: i64,
        duration_ms: i64,
        volume: f32,
    ) {
        self.is_playing = playing;
        self.position_ms = position_ms.max(0);
        self.duration_ms = duration_ms.max(0);
        self.volume = volume.clamp(0.0, 1.0);
    }

    pub fn set_current_track(&mut self, id: i64) {
        if self.current_track_id != id {
            self.current_track_id = id;
            self.position_ms = 0;
            self.duration_ms = 0;
        }
    }
}
