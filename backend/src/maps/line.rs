//! Google's "encoded polyline" format with 5 decimals, about 1 metre. It writes only the
//! difference from the point before, so a road takes about a fifth of what JSON would. MapLibre
//! apps on both phones can read it.

use super::Point;

pub fn encode(points: &[Point]) -> String {
    let mut line = String::with_capacity(points.len() * 5);
    let (mut lat, mut lng) = (0, 0);
    for point in points {
        let next = (whole(point.lat), whole(point.lng));
        write(next.0 - lat, &mut line);
        write(next.1 - lng, &mut line);
        (lat, lng) = next;
    }
    line
}

fn whole(degrees: f64) -> i32 {
    (degrees * 1e5).round() as i32
}

/// Writes 5 bits at a time, the lowest first, as letters that are safe in JSON.
fn write(number: i32, line: &mut String) {
    // The sign moves to the last bit, so that small negative numbers stay short too.
    let mut bits = ((number << 1) ^ (number >> 31)) as u32;
    while bits >= 0x20 {
        line.push(char::from((0x20 | (bits & 0x1f)) as u8 + 63));
        bits >>= 5;
    }
    line.push(char::from(bits as u8 + 63));
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The example in Google's description of the format.
    #[test]
    fn matches_the_official_example() {
        let points = [(38.5, -120.2), (40.7, -120.95), (43.252, -126.453)]
            .map(|(lat, lng)| Point { lat, lng });
        assert_eq!(encode(&points), "_p~iF~ps|U_ulLnnqC_mqNvxq`@");
    }
}
