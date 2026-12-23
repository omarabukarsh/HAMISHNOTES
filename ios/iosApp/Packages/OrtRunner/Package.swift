// swift-tools-version:5.9
import PackageDescription

// تشغيل نماذج القراءة المحسّنة: مكتبة ONNX Runtime الرسمية من مايكروسوفت (الملف نفسه الذي توزّعه CocoaPods)
// مع غلاف C صغير. البصمة تضمن أن الملف المنزَّل هو نفسه في كل بناء.
let package = Package(
    name: "OrtRunner",
    platforms: [.iOS(.v17)],
    products: [.library(name: "COrt", targets: ["COrt"])],
    targets: [
        .binaryTarget(name: "onnxruntime", url: "https://download.onnxruntime.ai/pod-archive-onnxruntime-c-1.20.0.zip",
                      checksum: "50891a8aadd17d4811acb05ed151ba6c394129bb3ab14e843b0fc83a48d450ff"),
        .target(name: "COrt", dependencies: ["onnxruntime"],
                linkerSettings: [.linkedLibrary("c++"), .linkedFramework("CoreML"), .linkedFramework("Foundation")])
    ]
)
