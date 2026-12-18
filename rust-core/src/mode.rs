//! Lejátszási módok állapotgépe.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PlaybackMode {
    RepeatAll = 0,
    RepeatOne = 1,
    Shuffle = 2,
}

impl PlaybackMode {
    pub fn from_code(code: i32) -> Self {
        match code {
            1 => PlaybackMode::RepeatOne,
            2 => PlaybackMode::Shuffle,
            _ => PlaybackMode::RepeatAll,
        }
    }

    pub fn from_flags(repeat_one: bool, shuffle_enabled: bool) -> Self {
        if shuffle_enabled {
            PlaybackMode::Shuffle
        } else if repeat_one {
            PlaybackMode::RepeatOne
        } else {
            PlaybackMode::RepeatAll
        }
    }

    pub fn code(self) -> i32 {
        self as i32
    }

    /// A következő mód a körben: Összes ismétlése -> Egy dal -> Keverés -> Összes.
    pub fn next(self) -> Self {
        match self {
            PlaybackMode::RepeatAll => PlaybackMode::RepeatOne,
            PlaybackMode::RepeatOne => PlaybackMode::Shuffle,
            PlaybackMode::Shuffle => PlaybackMode::RepeatAll,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cycle_order_matches_app_behaviour() {
        let mut mode = PlaybackMode::RepeatAll;
        mode = mode.next();
        assert_eq!(mode, PlaybackMode::RepeatOne);
        mode = mode.next();
        assert_eq!(mode, PlaybackMode::Shuffle);
        mode = mode.next();
        assert_eq!(mode, PlaybackMode::RepeatAll);
    }

    #[test]
    fn flags_round_trip() {
        assert_eq!(PlaybackMode::from_flags(false, false), PlaybackMode::RepeatAll);
        assert_eq!(PlaybackMode::from_flags(true, false), PlaybackMode::RepeatOne);
        assert_eq!(PlaybackMode::from_flags(true, true), PlaybackMode::Shuffle);
        assert_eq!(PlaybackMode::from_code(2), PlaybackMode::Shuffle);
        assert_eq!(PlaybackMode::Shuffle.code(), 2);
    }
}
