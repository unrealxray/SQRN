use std::path::PathBuf;

#[derive(Debug, Clone)]
pub struct ForegroundSnapshot {
    pub hwnd_raw: isize,
    pub pid: u32,
    pub exe_path: Option<PathBuf>,
    pub exe_name: String,
    pub window_title: Option<String>,
}

#[cfg(windows)]
mod imp {
    use super::ForegroundSnapshot;
    use std::ffi::OsString;
    use std::os::windows::ffi::OsStringExt;
    use std::path::PathBuf;

    use windows::core::Interface;
    use windows::core::PWSTR;
    use windows::Win32::Foundation::{CloseHandle, HWND, LPARAM, WPARAM};
    use windows::Win32::Media::Audio::Endpoints::IAudioMeterInformation;
    use windows::Win32::Media::Audio::{
        eConsole, eRender, AudioSessionStateActive, IAudioSessionManager2, IMMDeviceEnumerator,
        MMDeviceEnumerator,
    };
    use windows::Win32::System::Com::{
        CoCreateInstance, CoInitializeEx, CLSCTX_ALL, COINIT_MULTITHREADED,
    };
    use windows::Win32::System::Performance::{
        QueryPerformanceCounter, QueryPerformanceFrequency,
    };
    use windows::Win32::System::SystemInformation::GetTickCount64;
    use windows::Win32::System::Threading::{
        OpenProcess, QueryFullProcessImageNameW, PROCESS_NAME_WIN32,
        PROCESS_QUERY_LIMITED_INFORMATION,
    };
    use windows::Win32::UI::Input::KeyboardAndMouse::{GetLastInputInfo, LASTINPUTINFO};
    use windows::Win32::UI::WindowsAndMessaging::{
        GetAncestor, GetForegroundWindow, GetWindowTextLengthW, GetWindowTextW,
        GetWindowThreadProcessId, PostMessageW, ShowWindow, GA_ROOT, SW_MINIMIZE, WM_CLOSE,
    };

    pub fn monotonic_ms() -> i64 {
        unsafe {
            let mut freq = 0i64;
            let mut counter = 0i64;
            if QueryPerformanceFrequency(&mut freq).is_ok()
                && freq > 0
                && QueryPerformanceCounter(&mut counter).is_ok()
            {
                ((counter as i128 * 1000) / freq as i128) as i64
            } else {
                GetTickCount64() as i64
            }
        }
    }

    pub fn idle_duration_ms() -> i64 {
        unsafe {
            let mut lii = LASTINPUTINFO {
                cbSize: std::mem::size_of::<LASTINPUTINFO>() as u32,
                dwTime: 0,
            };
            if GetLastInputInfo(&mut lii).as_bool() {
                let tick32 = GetTickCount64() as u32;
                tick32.wrapping_sub(lii.dwTime) as i64
            } else {
                0
            }
        }
    }

    pub fn active_foreground() -> Option<ForegroundSnapshot> {
        unsafe {
            let hwnd = GetForegroundWindow();
            if hwnd.0.is_null() {
                return None;
            }

            let mut pid = 0u32;
            GetWindowThreadProcessId(hwnd, Some(&mut pid));
            if pid == 0 {
                return None;
            }

            let len = GetWindowTextLengthW(hwnd);
            let window_title = if len > 0 {
                let mut buf = vec![0u16; (len + 1) as usize];
                let copied = GetWindowTextW(hwnd, &mut buf);
                if copied > 0 {
                    Some(
                        OsString::from_wide(&buf[..copied as usize])
                            .to_string_lossy()
                            .to_string(),
                    )
                } else {
                    None
                }
            } else {
                None
            };

            let exe_path = query_process_exe_path(pid);
            let exe_name = exe_path
                .as_ref()
                .and_then(|p| p.file_name())
                .map(|n| n.to_string_lossy().to_string())
                .unwrap_or_else(|| format!("pid_{pid}"));

            Some(ForegroundSnapshot {
                hwnd_raw: hwnd.0 as isize,
                pid,
                exe_path,
                exe_name,
                window_title,
            })
        }
    }

    unsafe fn query_process_exe_path(pid: u32) -> Option<PathBuf> {
        let handle = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid).ok()?;
        let mut buf = vec![0u16; 1024];
        let mut size = buf.len() as u32;
        let ok = QueryFullProcessImageNameW(
            handle,
            PROCESS_NAME_WIN32,
            PWSTR(buf.as_mut_ptr()),
            &mut size,
        )
        .is_ok();
        let _ = CloseHandle(handle);
        if ok && size > 0 {
            Some(PathBuf::from(OsString::from_wide(&buf[..size as usize])))
        } else {
            None
        }
    }

    /// Queries Windows Core Audio (`IAudioSessionManager2`) for maximum active session peak.
    pub fn max_active_audio_peak() -> f32 {
        unsafe {
            let _ = CoInitializeEx(None, COINIT_MULTITHREADED);
            let Ok(enumerator): Result<IMMDeviceEnumerator, _> =
                CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
            else {
                return 0.0;
            };
            let Ok(device) = enumerator.GetDefaultAudioEndpoint(eRender, eConsole) else {
                return 0.0;
            };
            let Ok(mgr) = device.Activate::<IAudioSessionManager2>(CLSCTX_ALL, None) else {
                return 0.0;
            };
            let Ok(sessions) = mgr.GetSessionEnumerator() else {
                return 0.0;
            };
            let Ok(count) = sessions.GetCount() else {
                return 0.0;
            };

            let mut max_peak = 0.0f32;
            for i in 0..count {
                let Ok(ctrl) = sessions.GetSession(i) else {
                    continue;
                };
                let Ok(state) = ctrl.GetState() else {
                    continue;
                };
                if state != AudioSessionStateActive {
                    continue;
                }
                if let Ok(meter) = ctrl.cast::<IAudioMeterInformation>() {
                    if let Ok(peak) = meter.GetPeakValue() {
                        if peak > max_peak {
                            max_peak = peak;
                        }
                    }
                }
            }
            max_peak
        }
    }

    /// Strictly user-space Hard Block: resolve top-level root window, minimize immediately,
    /// and request graceful window close (`WM_CLOSE`). Never targets SQRN's own process.
    pub fn enforce_hard_block_window(hwnd_raw: isize) -> bool {
        if hwnd_raw == 0 {
            return false;
        }
        unsafe {
            let raw = HWND(hwnd_raw as *mut core::ffi::c_void);
            let root = GetAncestor(raw, GA_ROOT);
            let target = if !root.0.is_null() { root } else { raw };

            let mut pid = 0u32;
            GetWindowThreadProcessId(target, Some(&mut pid));
            if pid == 0 || pid == std::process::id() {
                return false;
            }

            let _ = ShowWindow(target, SW_MINIMIZE);
            let posted = PostMessageW(target, WM_CLOSE, WPARAM(0), LPARAM(0)).is_ok();
            posted || ShowWindow(target, SW_MINIMIZE).as_bool()
        }
    }
}

#[cfg(not(windows))]
mod imp {
    use super::ForegroundSnapshot;
    use std::time::{SystemTime, UNIX_EPOCH};

    pub fn monotonic_ms() -> i64 {
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0)
    }

    pub fn idle_duration_ms() -> i64 {
        0
    }

    pub fn active_foreground() -> Option<ForegroundSnapshot> {
        None
    }

    pub fn max_active_audio_peak() -> f32 {
        0.0
    }

    pub fn enforce_hard_block_window(_hwnd_raw: isize) -> bool {
        false
    }
}

pub use imp::{
    active_foreground, enforce_hard_block_window, idle_duration_ms, max_active_audio_peak,
    monotonic_ms,
};
