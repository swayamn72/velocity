use crate::error::ApiError;

/// Checks a short text such as a name: on one line, not empty and not too long.
/// Spaces at the start and end are removed.
pub fn clean(text: &str, max_length: usize) -> Result<String, ApiError> {
    let text = text.trim();
    let length = text.chars().count();
    if (1..=max_length).contains(&length) && !text.chars().any(char::is_control) {
        Ok(text.to_owned())
    } else {
        Err(ApiError::InvalidRequest)
    }
}
