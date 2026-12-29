//! Which cores to run on: tinyasr's steps wait for their slowest part, so little cores only hold the big ones up.

use std::fs;

/// More threads than this gain nothing for a model of this size and take cores from the rest of the phone.
const MAX_THREADS: usize = 4;

fn read(cpu: usize, file: &str) -> Option<u64> {
    fs::read_to_string(format!("/sys/devices/system/cpu/cpu{cpu}/{file}")).ok()?.trim().parse().ok()
}

/// Relative speed of each core: the kernel's capacity, or the top clock where it gives none.
fn speeds() -> Vec<u64> {
    // SAFETY: sysconf only reads a system setting.
    let n = unsafe { libc::sysconf(libc::_SC_NPROCESSORS_CONF) }.clamp(1, 64) as usize;
    for file in ["cpu_capacity", "cpufreq/cpuinfo_max_freq"] {
        let v: Vec<u64> = (0..n).map(|c| read(c, file).unwrap_or(0)).collect();
        if v.iter().any(|&x| x > 0) {
            return v;
        }
    }
    Vec::new()
}

/// Keeps the calling thread, and the threads it starts, on the fastest cores. Returns how many threads to use there;
/// 1 when the cores are unknown or the system refuses (nothing is pinned then).
pub fn pin_to_big_cores() -> usize {
    let speeds = speeds();
    let max = speeds.iter().copied().max().unwrap_or(0);
    let big: Vec<usize> = (0..speeds.len()).filter(|&c| max > 0 && speeds[c] * 10 >= max * 9).collect();
    if big.is_empty() {
        return 1;
    }
    // SAFETY: an all-zero cpu_set_t is the empty set, every index is below CPU_SETSIZE, and 0 is this thread.
    let ok = unsafe {
        let mut set: libc::cpu_set_t = std::mem::zeroed();
        for &c in &big {
            libc::CPU_SET(c, &mut set);
        }
        libc::sched_setaffinity(0, size_of::<libc::cpu_set_t>(), &set) == 0
    };
    if ok { big.len().min(MAX_THREADS) } else { 1 }
}
