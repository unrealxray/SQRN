use std::path::{Path, PathBuf};

/// Extracts the official Windows executable icon (`SHGetFileInfoW`) and caches it as a crisp RGBA PNG.
pub fn extract_and_cache_icon(
    exe_path: &Path,
    app_id: &str,
    cache_dir: &Path,
) -> Option<PathBuf> {
    let safe_name: String = app_id
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == '_' { c } else { '_' })
        .collect();
    let out_path = cache_dir.join(format!("{safe_name}.png"));
    if out_path.exists() {
        return Some(out_path);
    }
    let _ = std::fs::create_dir_all(cache_dir);
    extract_platform_icon(exe_path, &out_path).ok()?;
    Some(out_path)
}

#[cfg(windows)]
fn extract_platform_icon(exe_path: &Path, out_path: &Path) -> anyhow::Result<()> {
    use std::os::windows::ffi::OsStrExt;
    use windows::core::PCWSTR;
    use windows::Win32::Graphics::Gdi::{
        DeleteObject, GetDC, GetDIBits, GetObjectW, ReleaseDC, BITMAP, BITMAPINFO,
        BITMAPINFOHEADER, BI_RGB, DIB_RGB_COLORS,
    };
    use windows::Win32::Storage::FileSystem::FILE_FLAGS_AND_ATTRIBUTES;
    use windows::Win32::UI::Shell::{SHGetFileInfoW, SHFILEINFOW, SHGFI_ICON, SHGFI_LARGEICON};
    use windows::Win32::UI::WindowsAndMessaging::{DestroyIcon, GetIconInfo, ICONINFO};

    let mut wide: Vec<u16> = exe_path.as_os_str().encode_wide().collect();
    wide.push(0);

    unsafe {
        let mut shfi = SHFILEINFOW::default();
        let res = SHGetFileInfoW(
            PCWSTR(wide.as_ptr()),
            FILE_FLAGS_AND_ATTRIBUTES(0),
            Some(&mut shfi),
            std::mem::size_of::<SHFILEINFOW>() as u32,
            SHGFI_ICON | SHGFI_LARGEICON,
        );
        if res == 0 || shfi.hIcon.is_invalid() {
            anyhow::bail!("SHGetFileInfoW returned no icon");
        }

        let mut icon_info = ICONINFO::default();
        let got_info = GetIconInfo(shfi.hIcon, &mut icon_info).is_ok();
        let _ = DestroyIcon(shfi.hIcon);
        if !got_info || icon_info.hbmColor.is_invalid() {
            if !icon_info.hbmMask.is_invalid() {
                let _ = DeleteObject(icon_info.hbmMask);
            }
            anyhow::bail!("GetIconInfo failed");
        }

        let mut bmp = BITMAP::default();
        let got_bmp = GetObjectW(
            icon_info.hbmColor,
            std::mem::size_of::<BITMAP>() as i32,
            Some(&mut bmp as *mut _ as *mut core::ffi::c_void),
        );
        let w = bmp.bmWidth.max(0) as u32;
        let h = bmp.bmHeight.max(0) as u32;
        if got_bmp == 0 || w == 0 || h == 0 || w > 512 || h > 512 {
            let _ = DeleteObject(icon_info.hbmColor);
            if !icon_info.hbmMask.is_invalid() {
                let _ = DeleteObject(icon_info.hbmMask);
            }
            anyhow::bail!("invalid icon bitmap dimensions");
        }

        let mut bmi = BITMAPINFO {
            bmiHeader: BITMAPINFOHEADER {
                biSize: std::mem::size_of::<BITMAPINFOHEADER>() as u32,
                biWidth: w as i32,
                biHeight: -(h as i32), // top-down DIB
                biPlanes: 1,
                biBitCount: 32,
                biCompression: BI_RGB.0,
                ..Default::default()
            },
            ..Default::default()
        };

        let mut bgra = vec![0u8; (w * h * 4) as usize];
        let hdc = GetDC(None);
        let lines = GetDIBits(
            hdc,
            icon_info.hbmColor,
            0,
            h,
            Some(bgra.as_mut_ptr() as *mut core::ffi::c_void),
            &mut bmi,
            DIB_RGB_COLORS,
        );
        ReleaseDC(None, hdc);
        let _ = DeleteObject(icon_info.hbmColor);
        if !icon_info.hbmMask.is_invalid() {
            let _ = DeleteObject(icon_info.hbmMask);
        }

        if lines == 0 {
            anyhow::bail!("GetDIBits failed");
        }

        // Convert BGRA -> RGBA
        let mut rgba = vec![0u8; bgra.len()];
        let mut any_alpha = false;
        for chunk in bgra.chunks_exact(4) {
            if chunk[3] != 0 {
                any_alpha = true;
                break;
            }
        }
        for (src, dst) in bgra.chunks_exact(4).zip(rgba.chunks_exact_mut(4)) {
            dst[0] = src[2];
            dst[1] = src[1];
            dst[2] = src[0];
            dst[3] = if any_alpha { src[3] } else { 255 };
        }

        let file = std::fs::File::create(out_path)?;
        let writer = std::io::BufWriter::new(file);
        let mut encoder = png::Encoder::new(writer, w, h);
        encoder.set_color(png::ColorType::Rgba);
        encoder.set_depth(png::BitDepth::Eight);
        let mut png_writer = encoder.write_header()?;
        png_writer.write_image_data(&rgba)?;
    }

    Ok(())
}

#[cfg(not(windows))]
fn extract_platform_icon(_exe_path: &Path, _out_path: &Path) -> anyhow::Result<()> {
    anyhow::bail!("icon extraction requires Windows")
}
