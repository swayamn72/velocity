// Migrations are built into the program, so rebuild when one is added.
fn main() {
    println!("cargo:rerun-if-changed=migrations");
}
