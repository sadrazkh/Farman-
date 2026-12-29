//! Events in the JSON form documented in tinyasr.h (tinyasr's own writer is private to its C API).

use std::fmt::Write;

use tinyasr::{Event, Word};

pub fn events(ev: &[Event]) -> String {
    let mut o = String::from("[");
    for (i, e) in ev.iter().enumerate() {
        if i > 0 {
            o.push(',');
        }
        match e {
            Event::Commit(w) => {
                o.push_str("{\"type\":\"commit\",\"words\":");
                words(w, &mut o);
            }
            Event::Replace(w) => {
                o.push_str("{\"type\":\"replace\",\"words\":");
                words(w, &mut o);
            }
            Event::Partial { open, tail } => {
                o.push_str("{\"type\":\"partial\",\"open\":");
                words(open, &mut o);
                o.push_str(",\"tail\":");
                words(tail, &mut o);
            }
            Event::Eou { at, p } => {
                let _ = write!(o, "{{\"type\":\"eou\",\"at\":{:.2},\"p\":{:.3}", finite(*at), finite(*p));
            }
        }
        o.push('}');
    }
    o.push(']');
    o
}

fn finite(v: f32) -> f32 {
    if v.is_finite() { v } else { 0.0 }
}

fn words(ws: &[Word], o: &mut String) {
    o.push('[');
    for (i, w) in ws.iter().enumerate() {
        if i > 0 {
            o.push(',');
        }
        o.push_str("{\"text\":\"");
        for c in w.text.chars() {
            match c {
                '"' => o.push_str("\\\""),
                '\\' => o.push_str("\\\\"),
                c if (c as u32) < 0x20 => {
                    let _ = write!(o, "\\u{:04x}", c as u32);
                }
                c => o.push(c),
            }
        }
        let _ = write!(o, "\",\"start\":{:.2},\"end\":{:.2}", finite(w.start), finite(w.end));
        o.push_str(if w.join { ",\"join\":true}" } else { "}" });
    }
    o.push(']');
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn same_form_as_the_c_api() {
        let w = |t: &str, join| Word { text: t.into(), start: 0.52, end: 0.9, join };
        let ev = [
            Event::Commit(vec![w("سلام \"x\"\n", false)]),
            Event::Partial { open: vec![], tail: vec![w("a", true)] },
            Event::Eou { at: 3.1, p: f32::NAN },
        ];
        assert_eq!(
            events(&ev),
            "[{\"type\":\"commit\",\"words\":[{\"text\":\"سلام \\\"x\\\"\\u000a\",\"start\":0.52,\"end\":0.90}]},\
             {\"type\":\"partial\",\"open\":[],\"tail\":[{\"text\":\"a\",\"start\":0.52,\"end\":0.90,\"join\":true}]},\
             {\"type\":\"eou\",\"at\":3.10,\"p\":0.000}]"
        );
        assert_eq!(events(&[]), "[]");
    }
}
