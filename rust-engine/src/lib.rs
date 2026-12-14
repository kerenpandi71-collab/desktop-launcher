use jni::objects::{JClass, JObjectArray, JString};
use jni::sys::{jint, jintArray, jstring};
use jni::JNIEnv;

fn rank_candidates(query: &str, candidates: &[String]) -> Vec<jint> {
    let query = query.trim().to_lowercase();
    if query.is_empty() {
        return (0..candidates.len()).map(|i| i as jint).collect();
    }

    let mut matches: Vec<(u8, usize)> = candidates
        .iter()
        .enumerate()
        .filter_map(|(index, candidate)| {
            let mut parts = candidate.splitn(2, '\n');
            let label = parts.next().unwrap_or("").to_lowercase();
            let package = parts.next().unwrap_or("").to_lowercase();

            let score = if label == query {
                0
            } else if label.starts_with(&query) {
                1
            } else if label.contains(&query) {
                2
            } else if package.starts_with(&query) {
                3
            } else if package.contains(&query) {
                4
            } else {
                return None;
            };
            Some((score, index))
        })
        .collect();

    matches.sort_by_key(|(score, index)| (*score, *index));
    matches.into_iter().map(|(_, index)| index as jint).collect()
}

#[no_mangle]
pub extern "system" fn Java_com_kerenpandi_desktop_RustEngine_nativeEngineVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    env.new_string(env!("CARGO_PKG_VERSION"))
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_kerenpandi_desktop_RustEngine_nativeFilterIndices(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
    candidates: JObjectArray,
) -> jintArray {
    let query: String = match env.get_string(&query) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let length = match env.get_array_length(&candidates) {
        Ok(value) => value,
        Err(_) => return std::ptr::null_mut(),
    };

    let mut values = Vec::with_capacity(length as usize);
    for index in 0..length {
        let object = match env.get_object_array_element(&candidates, index) {
            Ok(value) => value,
            Err(_) => return std::ptr::null_mut(),
        };
        let value = JString::from(object);
        let value: String = match env.get_string(&value) {
            Ok(value) => value.into(),
            Err(_) => String::new(),
        };
        values.push(value);
    }

    let indices = rank_candidates(&query, &values);
    let output = match env.new_int_array(indices.len() as i32) {
        Ok(array) => array,
        Err(_) => return std::ptr::null_mut(),
    };
    if env.set_int_array_region(&output, 0, &indices).is_err() {
        return std::ptr::null_mut();
    }
    output.into_raw()
}


fn area_is_free(cols: i32, rows: i32, cx: i32, cy: i32, sx: i32, sy: i32, occupied: &[i32]) -> bool {
    if cols <= 0 || rows <= 0 || cx < 0 || cy < 0 || sx <= 0 || sy <= 0
        || cx + sx > cols || cy + sy > rows || occupied.len() % 4 != 0 {
        return false;
    }
    !occupied.chunks_exact(4).any(|r| {
        let (ox, oy, ow, oh) = (r[0], r[1], r[2], r[3]);
        ow > 0 && oh > 0 && cx < ox + ow && cx + sx > ox && cy < oy + oh && cy + sy > oy
    })
}

fn find_free_cell(cols: i32, rows: i32, sx: i32, sy: i32, px: i32, py: i32, occupied: &[i32]) -> Option<[i32; 2]> {
    if cols <= 0 || rows <= 0 || sx <= 0 || sy <= 0 || sx > cols || sy > rows || occupied.len() % 4 != 0 { return None; }
    let mut best: Option<([i32; 2], i64)> = None;
    for y in 0..=(rows - sy) {
        for x in 0..=(cols - sx) {
            let blocked = occupied.chunks_exact(4).any(|r| {
                let (ox, oy, ow, oh) = (r[0], r[1], r[2], r[3]);
                ow > 0 && oh > 0 && x < ox + ow && x + sx > ox && y < oy + oh && y + sy > oy
            });
            if blocked { continue; }
            let dx = (x - px) as i64; let dy = (y - py) as i64;
            let distance = dx * dx + dy * dy;
            if best.map(|(_, d)| distance < d).unwrap_or(true) { best = Some(([x, y], distance)); }
        }
    }
    best.map(|(cell, _)| cell)
}


#[no_mangle]
pub extern "system" fn Java_com_kerenpandi_desktop_RustEngine_nativeIsAreaFree(
    mut env: JNIEnv, _class: JClass, cols: jint, rows: jint, cx: jint, cy: jint,
    sx: jint, sy: jint, occupied: jni::objects::JIntArray,
) -> jint {
    let len = match env.get_array_length(&occupied) { Ok(v) => v, Err(_) => return 0 };
    let mut values = vec![0i32; len as usize];
    if env.get_int_array_region(&occupied, 0, &mut values).is_err() { return 0; }
    if area_is_free(cols, rows, cx, cy, sx, sy, &values) { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_kerenpandi_desktop_RustEngine_nativeFindFreeCell(
    mut env: JNIEnv, _class: JClass, cols: jint, rows: jint, sx: jint, sy: jint,
    px: jint, py: jint, occupied: jni::objects::JIntArray,
) -> jintArray {
    let len = match env.get_array_length(&occupied) { Ok(v) => v, Err(_) => return std::ptr::null_mut() };
    let mut values = vec![0i32; len as usize];
    if env.get_int_array_region(&occupied, 0, &mut values).is_err() { return std::ptr::null_mut(); }
    let result = find_free_cell(cols, rows, sx, sy, px, py, &values).map(|v| v.to_vec()).unwrap_or_default();
    let output = match env.new_int_array(result.len() as i32) { Ok(v) => v, Err(_) => return std::ptr::null_mut() };
    if env.set_int_array_region(&output, 0, &result).is_err() { return std::ptr::null_mut(); }
    output.into_raw()
}

#[cfg(test)]
mod tests {
    use super::{area_is_free, find_free_cell, rank_candidates};

    #[test]
    fn exact_and_prefix_matches_rank_first() {
        let candidates = vec![
            "Chrome\ncom.android.chrome".to_string(),
            "Chromium\norg.chromium".to_string(),
            "Google Chrome\ncom.google.android.chrome".to_string(),
        ];
        assert_eq!(rank_candidates("chr", &candidates), vec![0, 1, 2]);
    }

    #[test]
    fn package_names_are_searchable() {
        let candidates = vec![
            "Browser\ncom.example.browser".to_string(),
            "Files\ncom.android.documentsui".to_string(),
        ];
        assert_eq!(rank_candidates("documentsui", &candidates), vec![1]);
    }

    #[test]
    fn nearest_free_grid_cell_respects_occupied_rectangles() {
        let occupied = [0, 0, 1, 1, 1, 0, 1, 1];
        assert_eq!(find_free_cell(3, 2, 1, 1, 0, 0, &occupied), Some([0, 1]));
    }

    #[test]
    fn full_grid_has_no_free_cell() {
        let occupied = [0, 0, 2, 2];
        assert_eq!(find_free_cell(2, 2, 1, 1, 0, 0, &occupied), None);
    }

    #[test]
    fn empty_query_preserves_original_order() {
        let candidates = vec!["Zed\nz".to_string(), "Alpha\na".to_string()];
        assert_eq!(rank_candidates("", &candidates), vec![0, 1]);
    }
}
