// swift-tools-version:5.9
import PackageDescription

// تشغيل نماذج القراءة المحسّنة: مكتبة ONNX Runtime الرسمية من مايكروسوفت مع غلاف C صغير.
// قبل فتح المشروع: ./fetch.sh ينزّل المكتبة ويتحقق من بصمتها.
let package = Package(
    name: "OrtRunner",
    platforms: [.iOS(.v17)],
    products: [.library(name: "COrt", targets: ["COrt"])],
    targets: [
        .binaryTarget(name: "onnxruntime", path: "onnxruntime.xcframework"),
        .target(name: "COrt", dependencies: ["onnxruntime"],
                linkerSettings: [.linkedLibrary("c++"), .linkedFramework("CoreML"), .linkedFramework("Foundation")])
    ]
)
