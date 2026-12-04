// swift-tools-version: 6.2
import PackageDescription

let package = Package(
    name: "Modules",
    platforms: [.iOS(.v26)],
    products: [
        .library(name: "AppFoundation", targets: ["AppFoundation"]),
        .library(name: "DesignSystem", targets: ["DesignSystem"]),
        .library(name: "ReadingFeature", targets: ["ReadingFeature"]),
        .library(name: "MemorizationFeature", targets: ["MemorizationFeature"]),
        .library(name: "QiraatFeature", targets: ["QiraatFeature"]),
        .library(name: "MutshabehatFeature", targets: ["MutshabehatFeature"]),
        .library(name: "CloudSync", targets: ["CloudSync"]),
        .library(name: "BackupRestore", targets: ["BackupRestore"]),
        .library(name: "ReaderFeature", targets: ["ReaderFeature"]),
    ],
    dependencies: [
        .package(path: "../MushafCore"),
    ],
    targets: [
        .target(
            name: "AppFoundation",
            dependencies: [.product(name: "MushafCore", package: "MushafCore")],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .target(
            name: "DesignSystem",
            dependencies: [
                .product(name: "MushafCore", package: "MushafCore"),
                "AppFoundation",
            ]
        ),
        .target(
            name: "ReadingFeature",
            dependencies: [
                .product(name: "MushafCore", package: "MushafCore"),
                "AppFoundation",
                "DesignSystem",
            ],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .target(
            name: "MemorizationFeature",
            dependencies: [
                .product(name: "MushafCore", package: "MushafCore"),
                "AppFoundation",
                "DesignSystem",
            ],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .target(
            name: "QiraatFeature",
            dependencies: [
                .product(name: "MushafCore", package: "MushafCore"),
                "AppFoundation",
                "DesignSystem",
            ],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .target(
            name: "MutshabehatFeature",
            dependencies: [
                .product(name: "MushafCore", package: "MushafCore"),
                "AppFoundation",
                "DesignSystem",
            ],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .target(
            name: "CloudSync",
            dependencies: [
                .product(name: "MushafCore", package: "MushafCore"),
                "AppFoundation",
                "DesignSystem",
            ],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .target(
            name: "BackupRestore",
            dependencies: [
                .product(name: "MushafCore", package: "MushafCore"),
                "AppFoundation",
                "DesignSystem",
            ],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .target(
            name: "ReaderFeature",
            dependencies: [
                .product(name: "MushafCore", package: "MushafCore"),
                "AppFoundation",
                "DesignSystem",
                "ReadingFeature",
                "MemorizationFeature",
                "QiraatFeature",
                "MutshabehatFeature",
            ],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
        .testTarget(
            name: "AppFoundationTests",
            dependencies: ["AppFoundation"]
        ),
        .testTarget(
            name: "DesignSystemTests",
            dependencies: ["DesignSystem", "AppFoundation"]
        ),
        .testTarget(
            name: "ReadingFeatureTests",
            dependencies: ["ReadingFeature", "AppFoundation", "DesignSystem"]
        ),
        .testTarget(
            name: "MemorizationFeatureTests",
            dependencies: ["MemorizationFeature", "AppFoundation", "DesignSystem"]
        ),
        .testTarget(
            name: "QiraatFeatureTests",
            dependencies: ["QiraatFeature", "AppFoundation", "DesignSystem"]
        ),
        .testTarget(
            name: "MutshabehatFeatureTests",
            dependencies: ["MutshabehatFeature", "AppFoundation", "DesignSystem"]
        ),
        .testTarget(
            name: "CloudSyncTests",
            dependencies: ["CloudSync", "AppFoundation"]
        ),
        .testTarget(
            name: "BackupRestoreTests",
            dependencies: ["BackupRestore", "AppFoundation", "DesignSystem"]
        ),
        .testTarget(
            name: "ReaderFeatureTests",
            dependencies: ["ReaderFeature", "AppFoundation", "DesignSystem", "ReadingFeature", "MemorizationFeature", "QiraatFeature", "MutshabehatFeature"]
        ),
    ]
)
