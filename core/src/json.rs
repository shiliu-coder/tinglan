//! Minimal JSON writer for the event/state documents handed to the host app.
//!
//! Only serialization is needed (the host parses with its own JSON library),
//! so this is a tiny builder instead of a dependency.

fn escape_into(buf: &mut String, s: &str) {
    buf.push('"');
    for c in s.chars() {
        match c {
            '"' => buf.push_str("\\\""),
            '\\' => buf.push_str("\\\\"),
            '\n' => buf.push_str("\\n"),
            '\r' => buf.push_str("\\r"),
            '\t' => buf.push_str("\\t"),
            '\u{08}' => buf.push_str("\\b"),
            '\u{0C}' => buf.push_str("\\f"),
            c if (c as u32) < 0x20 => buf.push_str(&format!("\\u{:04x}", c as u32)),
            c => buf.push(c),
        }
    }
    buf.push('"');
}

/// Builds a JSON object or array. Each method appends one member and returns
/// the writer, so documents read as a chain:
///
/// ```
/// use podcore::json::JsonWriter;
/// let doc = JsonWriter::object()
///     .str("name", "AirPods")
///     .num("level", 80)
///     .arr("items", |a| a.push_num(1).push_num(2))
///     .finish();
/// assert_eq!(doc, r#"{"name":"AirPods","level":80,"items":[1,2]}"#);
/// ```
///
/// Object keys are only valid on object writers and `push_*` only on array
/// writers; mixing them produces malformed JSON, so pick one per document.
#[derive(Debug, Clone)]
pub struct JsonWriter {
    buf: String,
    needs_comma: bool,
}

impl JsonWriter {
    /// Starts an object.
    pub fn object() -> Self {
        JsonWriter { buf: "{".to_string(), needs_comma: false }
    }

    /// Starts an array.
    pub fn array() -> Self {
        JsonWriter { buf: "[".to_string(), needs_comma: false }
    }

    fn before_value(&mut self, key: Option<&str>) {
        if self.needs_comma {
            self.buf.push(',');
        }
        if let Some(k) = key {
            escape_into(&mut self.buf, k);
            self.buf.push(':');
        }
        self.needs_comma = true;
    }

    fn append(mut self, key: Option<&str>, raw: String) -> Self {
        self.before_value(key);
        self.buf.push_str(&raw);
        self
    }

    fn nest(self, key: Option<&str>, inner: JsonWriter) -> Self {
        self.append(key, inner.finish())
    }

    // ---- object members -------------------------------------------------

    pub fn str(self, key: &str, value: &str) -> Self {
        let mut raw = String::with_capacity(value.len() + 2);
        escape_into(&mut raw, value);
        self.append(Some(key), raw)
    }

    pub fn num(self, key: &str, value: impl Into<i64>) -> Self {
        self.append(Some(key), value.into().to_string())
    }

    /// Finite floats print as decimal numbers; NaN/±inf print as `null`.
    pub fn float(self, key: &str, value: f32) -> Self {
        self.append(Some(key), format_float(value))
    }

    pub fn boolean(self, key: &str, value: bool) -> Self {
        self.append(Some(key), value.to_string())
    }

    /// Inserts pre-rendered JSON (e.g. `null`).
    pub fn raw(self, key: &str, value: &str) -> Self {
        self.append(Some(key), value.to_string())
    }

    /// `None` serializes as JSON `null`.
    pub fn opt_str(self, key: &str, value: Option<&str>) -> Self {
        match value {
            Some(v) => self.str(key, v),
            None => self.raw(key, "null"),
        }
    }

    /// `None` serializes as JSON `null`.
    pub fn opt_bool(self, key: &str, value: Option<bool>) -> Self {
        match value {
            Some(v) => self.boolean(key, v),
            None => self.raw(key, "null"),
        }
    }

    /// `None` serializes as JSON `null`.
    pub fn opt_num(self, key: &str, value: Option<i64>) -> Self {
        match value {
            Some(v) => self.num(key, v),
            None => self.raw(key, "null"),
        }
    }

    pub fn obj(self, key: &str, fill: impl FnOnce(JsonWriter) -> JsonWriter) -> Self {
        self.nest(Some(key), fill(JsonWriter::object()))
    }

    pub fn arr(self, key: &str, fill: impl FnOnce(JsonWriter) -> JsonWriter) -> Self {
        self.nest(Some(key), fill(JsonWriter::array()))
    }

    // ---- array elements -------------------------------------------------

    pub fn push_str(mut self, value: &str) -> Self {
        self.before_value(None);
        escape_into(&mut self.buf, value);
        self
    }

    pub fn push_num(self, value: impl Into<i64>) -> Self {
        self.append(None, value.into().to_string())
    }

    pub fn push_raw(self, value: &str) -> Self {
        self.append(None, value.to_string())
    }

    /// Appends a float element; NaN/±inf print as `null`.
    pub fn push_float(self, value: f32) -> Self {
        self.append(None, format_float(value))
    }

    pub fn push_obj(self, fill: impl FnOnce(JsonWriter) -> JsonWriter) -> Self {
        self.nest(None, fill(JsonWriter::object()))
    }

    pub fn push_arr(self, fill: impl FnOnce(JsonWriter) -> JsonWriter) -> Self {
        self.nest(None, fill(JsonWriter::array()))
    }

    // ---- completion -----------------------------------------------------

    /// Closes the document and returns it.
    pub fn finish(mut self) -> String {
        self.buf.push(if self.buf.starts_with('{') { '}' } else { ']' });
        self.buf
    }
}

fn format_float(v: f32) -> String {
    if v.is_finite() {
        let mut s = format!("{}", v as f64);
        if !s.contains('.') && !s.contains('e') && !s.contains('E') {
            s.push_str(".0");
        }
        s
    } else {
        "null".to_string()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn object_layout() {
        let doc = JsonWriter::object()
            .str("name", "AirPods")
            .num("level", 80u8)
            .boolean("ok", true)
            .raw("missing", "null")
            .float("ratio", 0.5)
            .arr("items", |a| a.push_num(1).push_num(2).push_str("x"))
            .obj("nested", |o| o.str("k", "v").obj("deeper", |d| d.boolean("leaf", false)))
            .finish();
        assert_eq!(
            doc,
            r#"{"name":"AirPods","level":80,"ok":true,"missing":null,"ratio":0.5,"items":[1,2,"x"],"nested":{"k":"v","deeper":{"leaf":false}}}"#
        );
    }

    #[test]
    fn array_of_objects_and_escaping() {
        let doc = JsonWriter::array()
            .push_obj(|o| o.str("type", "a\"b\\c\n\t\u{1}"))
            .push_obj(|o| o.num("type", 7))
            .push_arr(|a| a.push_num(-1))
            .finish();
        assert_eq!(doc, r#"[{"type":"a\"b\\c\n\t\u0001"},{"type":7},[-1]]"#);
    }

    #[test]
    fn non_finite_floats_become_null() {
        let doc = JsonWriter::object().float("a", f32::NAN).float("b", f32::INFINITY).float("c", 2.0).finish();
        assert_eq!(doc, r#"{"a":null,"b":null,"c":2.0}"#);
    }

    #[test]
    fn optional_members() {
        let doc = JsonWriter::object()
            .opt_str("a", Some("x"))
            .opt_str("b", None)
            .opt_bool("c", Some(false))
            .opt_bool("d", None)
            .opt_num("e", Some(3))
            .opt_num("f", None)
            .finish();
        assert_eq!(doc, r#"{"a":"x","b":null,"c":false,"d":null,"e":3,"f":null}"#);
    }

    #[test]
    fn empty_containers() {
        assert_eq!(JsonWriter::object().finish(), "{}");
        assert_eq!(JsonWriter::array().finish(), "[]");
    }
}
