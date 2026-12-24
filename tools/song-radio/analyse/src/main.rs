// an <music folder> <out.json> <threads> [sample size]
use bliss_audio::decoder::{symphonia::SymphoniaDecoder as D, Decoder};
use std::{fs, path::{Path, PathBuf}, sync::{atomic::{AtomicUsize, Ordering}, Mutex}, time::Instant};
fn walk(d: &Path, v: &mut Vec<PathBuf>) {
    for e in fs::read_dir(d).into_iter().flatten().flatten() {
        let p = e.path();
        if p.is_dir() { walk(&p, v) }
        else if matches!(p.extension().and_then(|x| x.to_str()).map(|x| x.to_lowercase()).as_deref(), Some("flac" | "mp3" | "ogg")) { v.push(p) }
    }
}
fn main() {
    let a: Vec<String> = std::env::args().collect();
    let root = Path::new(&a[1]);
    let n: usize = a[3].parse().unwrap();
    let mut f = vec![]; walk(root, &mut f); f.sort();
    if let Some(l) = a.get(4).and_then(|x| x.parse::<usize>().ok()) { let s = (f.len() / l).max(1); f = f.into_iter().step_by(s).take(l).collect(); }
    let next = AtomicUsize::new(0); let out = Mutex::new(vec![]); let t0 = Instant::now();
    std::thread::scope(|s| for _ in 0..n { s.spawn(|| loop {
        let i = next.fetch_add(1, Ordering::SeqCst);
        let Some(p) = f.get(i) else { break };
        let rel = p.strip_prefix(root).unwrap().to_string_lossy().to_string();
        let t = Instant::now();
        let dec = std::panic::catch_unwind(|| D::decode(p));
        let td = t.elapsed().as_secs_f64();
        let r = match dec {
            Ok(Ok(pre)) => {
                let dur = pre.sample_array.len() as f64 / 22050.0;
                match std::panic::catch_unwind(|| bliss_audio::Song::analyze(&pre.sample_array)) {
                    Ok(Ok(an)) => serde_json::json!({"path": rel, "v": an.as_vec(), "keys": [], "decode": td, "cpu": t.elapsed().as_secs_f64(), "dur": dur}),
                    e => serde_json::json!({"path": rel, "error": format!("{:?}", e.map(|x| x.err()).ok())}),
                }
            }
            e => serde_json::json!({"path": rel, "error": format!("{:?}", e.map(|x| x.err()).ok())}),
        };
        if let Some(e) = r.get("error") { println!("ERR {rel} {e}") }
        out.lock().unwrap().push(r);
    }); });
    let mut o = out.into_inner().unwrap(); o.sort_by_key(|x| x["path"].as_str().unwrap().to_string());
    println!("files {} threads {n} wall {:.1}s", o.len(), t0.elapsed().as_secs_f64());
    for ext in ["flac", "mp3"] {
        let c: Vec<_> = o.iter().filter(|x| x["cpu"].is_number() && x["path"].as_str().unwrap().to_lowercase().ends_with(ext)).collect();
        let m = |k: &str| c.iter().map(|x| x[k].as_f64().unwrap()).sum::<f64>() / c.len().max(1) as f64;
        println!("{ext}: {} songs, mean length {:.0}s, decode {:.2}s, total {:.2}s per song", c.len(), m("dur"), m("decode"), m("cpu"));
    }
    fs::write(&a[2], serde_json::to_string(&o).unwrap()).unwrap();
}
