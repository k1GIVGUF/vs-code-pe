use std::thread;

// 示例：Rust 并发求和（使用内置 rustc：rustc hello.rs -o hello.out && ./hello.out）
fn main() {
    let nums: Vec<i64> = (1..=10).collect();
    let handles: Vec<_> = nums
        .chunks(2)
        .map(|chunk| {
            let pair = chunk.to_vec();
            thread::spawn(move || pair.iter().map(|x| x * x).sum::<i64>())
        })
        .collect();
    let total: i64 = handles.into_iter().map(|h| h.join().unwrap()).sum();
    println!("Rust {}: 平方和 = {}", rustc_version_hint(), total);
}

fn rustc_version_hint() -> &'static str {
    "rustc (内置工具链)"
}
