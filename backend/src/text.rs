use crate::error::ApiError;

/// Checks a short text such as a name: on one line, not empty and not too long.
/// Spaces at the start and end are removed.
pub fn clean(text: &str, max_length: usize) -> Result<String, ApiError> {
    let text = clean_lines(text, max_length)?;
    if text.contains('\n') {
        return Err(ApiError::InvalidRequest);
    }
    Ok(text)
}

/// The same, but the text may have several lines.
pub fn clean_lines(text: &str, max_length: usize) -> Result<String, ApiError> {
    let text = text.trim();
    let length = text.chars().count();
    let has_bad_character = text.chars().any(|c| c.is_control() && c != '\n');
    if (1..=max_length).contains(&length) && !has_bad_character {
        Ok(text.to_owned())
    } else {
        Err(ApiError::InvalidRequest)
    }
}

/// `%`, `_` and `\` have a special meaning in a search, so they are marked as normal letters.
pub fn for_like(text: &str) -> String {
    text.replace('\\', "\\\\")
        .replace('%', "\\%")
        .replace('_', "\\_")
}
