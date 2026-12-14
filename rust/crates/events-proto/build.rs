//! Build script: runs *before* the crate compiles and generates Rust code from
//! `proto/events.proto` into `$OUT_DIR`. `src/lib.rs` pulls it in with
//! `tonic::include_proto!`.
//!
//! Since tonic 0.14 the prost-specific codegen lives in `tonic-prost-build`
//! (and the runtime codec in `tonic-prost`), so tonic itself is codec-agnostic.

fn main() -> Result<(), Box<dyn std::error::Error>> {
    // prost needs a `protoc` binary. A system protoc can be broken or missing
    // (Homebrew's was, on the machine this was written on: an abseil dylib
    // mismatch), so unless PROTOC is set explicitly we use the binary vendored
    // by `protoc-bin-vendored`. Same result on laptops, CI and Docker.
    let protoc = match std::env::var_os("PROTOC") {
        Some(path) => path.into(),
        None => protoc_bin_vendored::protoc_bin_path()?,
    };
    let mut config = tonic_prost_build::Config::new();
    config.protoc_executable(protoc);

    println!("cargo:rerun-if-changed=proto/events.proto");
    println!("cargo:rerun-if-env-changed=PROTOC");
    tonic_prost_build::configure()
        .build_client(true)
        .build_server(true)
        .compile_with_config(config, &["proto/events.proto"], &["proto"])?;
    Ok(())
}
