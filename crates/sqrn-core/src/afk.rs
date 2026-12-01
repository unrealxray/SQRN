use serde::{Deserialize, Serialize};

use crate::types::{ActivityState, MonotonicMs, UtcMs};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AfkState {
    Active,
    PassiveMedia,
    AfkIdle,
    AfkLocked,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AfkConfig {
    pub idle_threshold_ms: i64,
    pub passive_media_cap_ms: i64,
    pub passive_decay_split_ms: i64,
    pub audio_peak_threshold: f32,
    pub min_segment_duration_ms: i64,
}

impl Default for AfkConfig {
    fn default() -> Self {
        Self {
            idle_threshold_ms: 180_000,
            passive_media_cap_ms: 1_800_000,
            passive_decay_split_ms: 900_000,
            audio_peak_threshold: 0.005,
            min_segment_duration_ms: 1_000,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ForegroundApp {
    pub app_id: String,
    pub app_name: String,
    pub window_title: Option<String>,
    pub is_mirror_hint: bool,
}

#[derive(Debug, Clone, PartialEq)]
pub enum AfkSignal {
    ForegroundChanged {
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
        last_input_mono_ms: MonotonicMs,
        app: ForegroundApp,
    },
    Tick {
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
        last_input_mono_ms: MonotonicMs,
        audio_peak: f32,
        fullscreen_media: bool,
    },
    SessionLock {
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
    },
    SessionUnlock {
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
        app: Option<ForegroundApp>,
    },
    Shutdown {
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ClosedAfkSegment {
    pub start_mono_ms: MonotonicMs,
    pub end_mono_ms: MonotonicMs,
    pub duration_ms: i64,
    pub raw_start_utc_ms: UtcMs,
    pub raw_end_utc_ms: UtcMs,
    pub activity_state: ActivityState,
    pub app_id: String,
    pub app_name: String,
    pub window_title: Option<String>,
    pub is_mirror_hint: bool,
    pub passive_elapsed_ms: i64,
    pub retroactively_trimmed: bool,
}

#[derive(Debug, Clone)]
struct OpenSegment {
    start_mono_ms: MonotonicMs,
    raw_start_utc_ms: UtcMs,
    state: ActivityState,
    app: ForegroundApp,
    passive_origin_mono_ms: Option<MonotonicMs>,
    passive_tier_split_done: bool,
}

#[derive(Debug, Clone)]
pub struct AfkTracker {
    config: AfkConfig,
    state: AfkState,
    open: Option<OpenSegment>,
    last_app: Option<ForegroundApp>,
}

impl AfkTracker {
    pub fn new(config: AfkConfig) -> Self {
        Self {
            config,
            state: AfkState::Active,
            open: None,
            last_app: None,
        }
    }

    pub fn config(&self) -> &AfkConfig {
        &self.config
    }

    pub fn state(&self) -> AfkState {
        self.state
    }

    pub fn current_app(&self) -> Option<&ForegroundApp> {
        self.open.as_ref().map(|o| &o.app)
    }

    /// Returns `(app_id, elapsed_ms)` of the currently open in-flight active segment.
    pub fn open_elapsed_ms(&self, now_mono_ms: MonotonicMs) -> Option<(&str, i64)> {
        let open = self.open.as_ref()?;
        if !matches!(self.state, AfkState::Active | AfkState::PassiveMedia) {
            return None;
        }
        let elapsed = (now_mono_ms - open.start_mono_ms).max(0);
        Some((open.app.app_id.as_str(), elapsed))
    }

    /// Safely checkpoints an actively used open segment without harming AFK retroactive trim.
    /// Only flushes when recent user input confirms the user is genuinely active (`idle < 5s`).
    pub fn checkpoint_active(
        &mut self,
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
        last_input_mono_ms: MonotonicMs,
        min_elapsed_ms: i64,
    ) -> Option<ClosedAfkSegment> {
        if self.state != AfkState::Active {
            return None;
        }
        let idle_ms = (now_mono_ms - last_input_mono_ms).max(0);
        if idle_ms >= 5_000 {
            return None;
        }
        let open = self.open.as_mut()?;
        let elapsed = now_mono_ms - open.start_mono_ms;
        if elapsed < min_elapsed_ms.max(self.config.min_segment_duration_ms) {
            return None;
        }
        let seg = ClosedAfkSegment {
            start_mono_ms: open.start_mono_ms,
            end_mono_ms: now_mono_ms,
            duration_ms: elapsed,
            raw_start_utc_ms: open.raw_start_utc_ms,
            raw_end_utc_ms: open.raw_start_utc_ms + elapsed,
            activity_state: open.state,
            app_id: open.app.app_id.clone(),
            app_name: open.app.app_name.clone(),
            window_title: open.app.window_title.clone(),
            is_mirror_hint: open.app.is_mirror_hint,
            passive_elapsed_ms: 0,
            retroactively_trimmed: false,
        };
        open.start_mono_ms = now_mono_ms;
        open.raw_start_utc_ms = now_utc_ms;
        Some(seg)
    }

    pub fn handle_signal(&mut self, signal: AfkSignal) -> Vec<ClosedAfkSegment> {
        match signal {
            AfkSignal::ForegroundChanged {
                now_mono_ms,
                now_utc_ms,
                last_input_mono_ms,
                app,
            } => self.on_foreground_changed(now_mono_ms, now_utc_ms, last_input_mono_ms, app),
            AfkSignal::Tick {
                now_mono_ms,
                now_utc_ms,
                last_input_mono_ms,
                audio_peak,
                fullscreen_media,
            } => self.on_tick(
                now_mono_ms,
                now_utc_ms,
                last_input_mono_ms,
                audio_peak,
                fullscreen_media,
            ),
            AfkSignal::SessionLock { now_mono_ms, .. } => self.on_session_lock(now_mono_ms),
            AfkSignal::SessionUnlock {
                now_mono_ms,
                now_utc_ms,
                app,
            } => self.on_session_unlock(now_mono_ms, now_utc_ms, app),
            AfkSignal::Shutdown { now_mono_ms, .. } => self.on_shutdown(now_mono_ms),
        }
    }

    fn on_foreground_changed(
        &mut self,
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
        last_input_mono_ms: MonotonicMs,
        app: ForegroundApp,
    ) -> Vec<ClosedAfkSegment> {
        if self.state == AfkState::AfkLocked {
            return Vec::new();
        }

        let mut emitted = Vec::new();
        let idle_ms = (now_mono_ms - last_input_mono_ms).max(0);

        if let Some(open) = &self.open {
            if open.app == app && self.state == AfkState::Active {
                return emitted;
            }
        }

        if let Some(open) = self.open.take() {
            let mut close_mono = now_mono_ms;
            if open.state == ActivityState::PassiveMedia {
                if let Some(origin) = open.passive_origin_mono_ms {
                    close_mono = close_mono.min(origin + self.config.passive_media_cap_ms);
                }
            }
            self.emit_closed(open, close_mono, false, &mut emitted);
        }

        self.last_app = Some(app.clone());

        if self.state == AfkState::AfkIdle && idle_ms >= self.config.idle_threshold_ms {
            return emitted;
        }

        self.state = AfkState::Active;
        self.open = Some(OpenSegment {
            start_mono_ms: now_mono_ms,
            raw_start_utc_ms: now_utc_ms,
            state: ActivityState::Active,
            app,
            passive_origin_mono_ms: None,
            passive_tier_split_done: false,
        });

        emitted
    }

    fn on_tick(
        &mut self,
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
        last_input_mono_ms: MonotonicMs,
        audio_peak: f32,
        fullscreen_media: bool,
    ) -> Vec<ClosedAfkSegment> {
        let mut emitted = Vec::new();
        let idle_ms = (now_mono_ms - last_input_mono_ms).max(0);
        let media_active = audio_peak > self.config.audio_peak_threshold || fullscreen_media;

        match self.state {
            AfkState::AfkLocked => emitted,

            AfkState::AfkIdle => {
                if idle_ms < self.config.idle_threshold_ms {
                    self.state = AfkState::Active;
                    if let Some(app) = self.last_app.clone() {
                        let resume_mono = last_input_mono_ms.min(now_mono_ms);
                        let resume_utc = now_utc_ms - (now_mono_ms - resume_mono).max(0);
                        self.open = Some(OpenSegment {
                            start_mono_ms: resume_mono,
                            raw_start_utc_ms: resume_utc,
                            state: ActivityState::Active,
                            app,
                            passive_origin_mono_ms: None,
                            passive_tier_split_done: false,
                        });
                    }
                }
                emitted
            }

            AfkState::Active => {
                if idle_ms < self.config.idle_threshold_ms {
                    return emitted;
                }

                let Some(open) = self.open.take() else {
                    self.state = AfkState::AfkIdle;
                    return emitted;
                };

                let trim_mono = last_input_mono_ms.clamp(open.start_mono_ms, now_mono_ms);
                let trim_utc = open.raw_start_utc_ms + (trim_mono - open.start_mono_ms);
                let app = open.app.clone();

                if !media_active {
                    self.emit_closed(open, trim_mono, true, &mut emitted);
                    self.state = AfkState::AfkIdle;
                    return emitted;
                }

                // Transition Active -> PassiveMedia cleanly at last_input_mono_ms
                self.emit_closed(open, trim_mono, false, &mut emitted);
                self.state = AfkState::PassiveMedia;
                self.open = Some(OpenSegment {
                    start_mono_ms: trim_mono,
                    raw_start_utc_ms: trim_utc,
                    state: ActivityState::PassiveMedia,
                    app,
                    passive_origin_mono_ms: Some(trim_mono),
                    passive_tier_split_done: false,
                });

                self.advance_passive_media(now_mono_ms, &mut emitted);
                emitted
            }

            AfkState::PassiveMedia => {
                let origin_mono = self
                    .open
                    .as_ref()
                    .and_then(|o| o.passive_origin_mono_ms)
                    .unwrap_or(now_mono_ms);

                // Check if user resumed input
                if last_input_mono_ms > origin_mono && idle_ms < self.config.idle_threshold_ms {
                    if let Some(open) = self.open.take() {
                        let resume_mono = last_input_mono_ms
                            .clamp(open.start_mono_ms, origin_mono + self.config.passive_media_cap_ms)
                            .min(now_mono_ms);
                        let resume_utc =
                            open.raw_start_utc_ms + (resume_mono - open.start_mono_ms);
                        let app = open.app.clone();
                        self.emit_closed(open, resume_mono, false, &mut emitted);
                        self.state = AfkState::Active;
                        self.open = Some(OpenSegment {
                            start_mono_ms: resume_mono,
                            raw_start_utc_ms: resume_utc,
                            state: ActivityState::Active,
                            app,
                            passive_origin_mono_ms: None,
                            passive_tier_split_done: false,
                        });
                    } else {
                        self.state = AfkState::Active;
                    }
                    return emitted;
                }

                if !media_active {
                    if let Some(open) = self.open.take() {
                        let cap_mono = origin_mono + self.config.passive_media_cap_ms;
                        let end_mono = now_mono_ms.min(cap_mono);
                        self.emit_passive_with_split(open, end_mono, &mut emitted);
                    }
                    self.state = AfkState::AfkIdle;
                    return emitted;
                }

                self.advance_passive_media(now_mono_ms, &mut emitted);
                emitted
            }
        }
    }

    fn advance_passive_media(
        &mut self,
        now_mono_ms: MonotonicMs,
        emitted: &mut Vec<ClosedAfkSegment>,
    ) {
        let Some(open) = self.open.take() else {
            self.state = AfkState::AfkIdle;
            return;
        };

        let origin = open.passive_origin_mono_ms.unwrap_or(open.start_mono_ms);
        let cap_mono = origin + self.config.passive_media_cap_ms;
        let split_mono = origin + self.config.passive_decay_split_ms;

        if now_mono_ms >= cap_mono {
            self.emit_passive_with_split(open, cap_mono, emitted);
            self.state = AfkState::AfkIdle;
            return;
        }

        if !open.passive_tier_split_done
            && self.config.passive_decay_split_ms > 0
            && self.config.passive_decay_split_ms < self.config.passive_media_cap_ms
            && now_mono_ms >= split_mono
            && split_mono > open.start_mono_ms
        {
            let split_utc = open.raw_start_utc_ms + (split_mono - open.start_mono_ms);
            let app = open.app.clone();
            self.emit_closed(open, split_mono, false, emitted);
            self.open = Some(OpenSegment {
                start_mono_ms: split_mono,
                raw_start_utc_ms: split_utc,
                state: ActivityState::PassiveMedia,
                app,
                passive_origin_mono_ms: Some(origin),
                passive_tier_split_done: true,
            });
            return;
        }

        self.open = Some(open);
    }

    fn emit_passive_with_split(
        &self,
        mut open: OpenSegment,
        end_mono_ms: MonotonicMs,
        emitted: &mut Vec<ClosedAfkSegment>,
    ) {
        let origin = open.passive_origin_mono_ms.unwrap_or(open.start_mono_ms);
        let split_mono = origin + self.config.passive_decay_split_ms;

        if !open.passive_tier_split_done
            && self.config.passive_decay_split_ms > 0
            && self.config.passive_decay_split_ms < self.config.passive_media_cap_ms
            && end_mono_ms > split_mono
            && split_mono > open.start_mono_ms
        {
            let split_utc = open.raw_start_utc_ms + (split_mono - open.start_mono_ms);
            let app = open.app.clone();
            self.emit_closed(open, split_mono, false, emitted);
            open = OpenSegment {
                start_mono_ms: split_mono,
                raw_start_utc_ms: split_utc,
                state: ActivityState::PassiveMedia,
                app,
                passive_origin_mono_ms: Some(origin),
                passive_tier_split_done: true,
            };
        }

        self.emit_closed(open, end_mono_ms, false, emitted);
    }

    fn on_session_lock(&mut self, now_mono_ms: MonotonicMs) -> Vec<ClosedAfkSegment> {
        let mut emitted = Vec::new();
        if let Some(open) = self.open.take() {
            if open.state == ActivityState::PassiveMedia {
                let origin = open.passive_origin_mono_ms.unwrap_or(open.start_mono_ms);
                let end_mono = now_mono_ms.min(origin + self.config.passive_media_cap_ms);
                self.emit_passive_with_split(open, end_mono, &mut emitted);
            } else {
                self.emit_closed(open, now_mono_ms, false, &mut emitted);
            }
        }
        self.state = AfkState::AfkLocked;
        emitted
    }

    fn on_session_unlock(
        &mut self,
        now_mono_ms: MonotonicMs,
        now_utc_ms: UtcMs,
        app: Option<ForegroundApp>,
    ) -> Vec<ClosedAfkSegment> {
        self.state = AfkState::Active;
        if let Some(new_app) = app {
            self.last_app = Some(new_app);
        }
        if let Some(active_app) = self.last_app.clone() {
            self.open = Some(OpenSegment {
                start_mono_ms: now_mono_ms,
                raw_start_utc_ms: now_utc_ms,
                state: ActivityState::Active,
                app: active_app,
                passive_origin_mono_ms: None,
                passive_tier_split_done: false,
            });
        }
        Vec::new()
    }

    fn on_shutdown(&mut self, now_mono_ms: MonotonicMs) -> Vec<ClosedAfkSegment> {
        let mut emitted = Vec::new();
        if let Some(open) = self.open.take() {
            if open.state == ActivityState::PassiveMedia {
                let origin = open.passive_origin_mono_ms.unwrap_or(open.start_mono_ms);
                let end_mono = now_mono_ms.min(origin + self.config.passive_media_cap_ms);
                self.emit_passive_with_split(open, end_mono, &mut emitted);
            } else {
                self.emit_closed(open, now_mono_ms, false, &mut emitted);
            }
        }
        emitted
    }

    fn emit_closed(
        &self,
        open: OpenSegment,
        end_mono_ms: MonotonicMs,
        retroactively_trimmed: bool,
        out: &mut Vec<ClosedAfkSegment>,
    ) {
        let clamped_end = end_mono_ms.max(open.start_mono_ms);
        let duration_ms = clamped_end - open.start_mono_ms;
        if duration_ms < self.config.min_segment_duration_ms {
            return;
        }
        let passive_elapsed_ms = match open.passive_origin_mono_ms {
            Some(origin) => (clamped_end - origin).max(0),
            None => 0,
        };
        out.push(ClosedAfkSegment {
            start_mono_ms: open.start_mono_ms,
            end_mono_ms: clamped_end,
            duration_ms,
            raw_start_utc_ms: open.raw_start_utc_ms,
            raw_end_utc_ms: open.raw_start_utc_ms + duration_ms,
            activity_state: open.state,
            app_id: open.app.app_id,
            app_name: open.app.app_name,
            window_title: open.app.window_title,
            is_mirror_hint: open.app.is_mirror_hint,
            passive_elapsed_ms,
            retroactively_trimmed,
        });
    }
}
