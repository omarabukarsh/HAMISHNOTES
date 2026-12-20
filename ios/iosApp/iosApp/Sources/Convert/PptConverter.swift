import Foundation

/// محوّل عروض باوربوينت القديمة (‎.ppt): قيد النقل من نسخة أندرويد.
enum PptConverter {
    static func isConvertible(_ url: URL) -> Bool { false }
    static func convert(_ input: URL, to output: URL) throws { throw PptxConverter.Failure.notPresentation }
}
