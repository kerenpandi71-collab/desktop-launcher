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

#[cfg(test)]
mod tests {
    use super::rank_candidates;

    #[test]
    fn exact_and_prefix_matches_rank_first() {
        let candidates = vec![
            "Chrome\ncom.android.chrome".to_string(),
            "Chromium\norg.chromium".to_string(),
            "Google Chrome\ncom.google.android.chrome".to_string(),
        ];
        assert_eq!(rank_candidates("chrome", &candidates), vec![0, 1, 2]);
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
    fn empty_query_preserves_original_order() {
        let candidates = vec!["Zed\nz".to_string(), "Alpha\na".to_string()];
        assert_eq!(rank_candidates("", &candidates), vec![0, 1]);
    }
}
