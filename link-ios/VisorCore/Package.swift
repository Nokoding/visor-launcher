// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "VisorCore",
    platforms: [.iOS(.v18), .macOS(.v15)],
    products: [.library(name: "VisorCore", targets: ["VisorCore"])],
    targets: [
        .target(name: "VisorCore"),
        .testTarget(name: "VisorCoreTests", dependencies: ["VisorCore"]),
    ]
)
