import Foundation
#if canImport(Compression)
import Compression
#endif

/// ملف zip بسيط (بلا zip64) لحزمة المادة .hamish: كتابة الملفات مخزّنة كما هي والنصوص مضغوطة،
/// وقراءة المخزّن والمضغوط (deflate) — ومنه ملفات أندرويد (ZipOutputStream).
enum Zip {
    struct Cancelled: Error {}
    struct Broken: Error {}

    // ------------------------------------------------------------ CRC-32

    private static let table: [UInt32] = (0..<256).map { i -> UInt32 in
        var c = UInt32(i)
        for _ in 0..<8 { c = (c & 1) != 0 ? 0xEDB8_8320 ^ (c >> 1) : c >> 1 }
        return c
    }

    static func crc32(_ data: Data, _ start: UInt32 = 0) -> UInt32 {
        var c = ~start
        data.withUnsafeBytes { (p: UnsafeRawBufferPointer) in
            for b in p { c = table[Int((c ^ UInt32(b)) & 0xFF)] ^ (c >> 8) }
        }
        return ~c
    }

    // ------------------------------------------------------------ deflate الخام

    static func deflate(_ d: Data) -> Data? {
        #if canImport(Compression)
        guard !d.isEmpty else { return nil }
        let cap = d.count + d.count / 10 + 1024
        var out = Data(count: cap)
        let n = out.withUnsafeMutableBytes { (o: UnsafeMutableRawBufferPointer) -> Int in
            d.withUnsafeBytes { (i: UnsafeRawBufferPointer) -> Int in
                compression_encode_buffer(o.bindMemory(to: UInt8.self).baseAddress!, cap,
                                          i.bindMemory(to: UInt8.self).baseAddress!, d.count, nil, COMPRESSION_ZLIB)
            }
        }
        guard n > 0 && n < d.count else { return nil }
        return out.prefix(n)
        #else
        return nil
        #endif
    }

    // ------------------------------------------------------------ الكتابة

    final class Writer {
        private struct Entry { let name: Data; let method: UInt16; let crc: UInt32; let csize: UInt32; let usize: UInt32; let offset: UInt32; let time: UInt16; let date: UInt16 }
        private let h: FileHandle
        private var entries: [Entry] = []
        private var offset: UInt64 = 0
        private let time: UInt16
        private let date: UInt16

        init(url: URL) throws {
            FileManager.default.createFile(atPath: url.path, contents: nil)
            h = try FileHandle(forWritingTo: url)
            let c = Calendar(identifier: .gregorian).dateComponents([.year, .month, .day, .hour, .minute, .second], from: Date())
            let hh: Int = c.hour ?? 0, mm: Int = c.minute ?? 0, ss: Int = (c.second ?? 0) / 2
            let yy: Int = max(0, (c.year ?? 1980) - 1980), mo: Int = c.month ?? 1, dd: Int = c.day ?? 1
            let t: Int = (hh << 11) | (mm << 5) | ss
            let d: Int = (yy << 9) | (mo << 5) | dd
            time = UInt16(truncatingIfNeeded: t)
            date = UInt16(truncatingIfNeeded: d)
        }

        private func write(_ d: Data) throws {
            try h.write(contentsOf: d)
            offset += UInt64(d.count)
            if offset > UInt64(UInt32.max) { throw Broken() }
        }

        private func local(_ name: Data, method: UInt16, crc: UInt32, csize: UInt32, usize: UInt32) -> Data {
            var b = Bytes()
            b.u32(0x0403_4b50); b.u16(20); b.u16(0x0800); b.u16(method); b.u16(time); b.u16(date)
            b.u32(crc); b.u32(csize); b.u32(usize); b.u16(UInt16(name.count)); b.u16(0)
            b.d.append(name)
            return b.d
        }

        /// بيانات صغيرة في الذاكرة؛ deflate للنصوص.
        func add(_ name: String, data: Data, compress: Bool = false) throws {
            let n = Data(name.utf8)
            let crc = Zip.crc32(data)
            let packed = compress ? Zip.deflate(data) : nil
            let body = packed ?? data
            let method: UInt16 = packed != nil ? 8 : 0
            let start = offset
            try write(local(n, method: method, crc: crc, csize: UInt32(body.count), usize: UInt32(data.count)))
            try write(body)
            entries.append(Entry(name: n, method: method, crc: crc, csize: UInt32(body.count), usize: UInt32(data.count), offset: UInt32(start), time: time, date: date))
        }

        /// ملف كبير يُنسخ على دفعات (مخزّن كما هو)، ثم يُكتب حجمه وCRC في رأسه.
        func add(_ name: String, file: URL, progress: ((Int64) -> Void)? = nil, cancelled: (() -> Bool)? = nil) throws {
            let n = Data(name.utf8)
            let start = offset
            try write(local(n, method: 0, crc: 0, csize: 0, usize: 0))
            let ins = try FileHandle(forReadingFrom: file)
            defer { try? ins.close() }
            var crc: UInt32 = 0
            var size: UInt64 = 0
            while true {
                if cancelled?() == true { throw Cancelled() }
                let chunk = try ins.read(upToCount: 256 * 1024) ?? Data()
                if chunk.isEmpty { break }
                crc = Zip.crc32(chunk, crc)
                try write(chunk)
                size += UInt64(chunk.count)
                progress?(Int64(size))
            }
            guard size <= UInt64(UInt32.max) else { throw Broken() }
            // تصحيح الرأس: CRC والحجمان
            try h.seek(toOffset: start + 14)
            var b = Bytes()
            b.u32(crc); b.u32(UInt32(size)); b.u32(UInt32(size))
            try h.write(contentsOf: b.d)
            try h.seek(toOffset: offset)
            entries.append(Entry(name: n, method: 0, crc: crc, csize: UInt32(size), usize: UInt32(size), offset: UInt32(start), time: time, date: date))
        }

        func finish() throws {
            let cdStart = offset
            for e in entries {
                var b = Bytes()
                b.u32(0x0201_4b50); b.u16(20); b.u16(20); b.u16(0x0800); b.u16(e.method); b.u16(e.time); b.u16(e.date)
                b.u32(e.crc); b.u32(e.csize); b.u32(e.usize); b.u16(UInt16(e.name.count)); b.u16(0); b.u16(0)
                b.u16(0); b.u16(0); b.u32(0); b.u32(e.offset)
                b.d.append(e.name)
                try write(b.d)
            }
            var b = Bytes()
            b.u32(0x0605_4b50); b.u16(0); b.u16(0); b.u16(UInt16(entries.count)); b.u16(UInt16(entries.count))
            b.u32(UInt32(offset - cdStart)); b.u32(UInt32(cdStart)); b.u16(0)
            try write(b.d)
            try h.close()
        }

        func abandon() { try? h.close() }
    }

    // ------------------------------------------------------------ القراءة

    struct Entry {
        let name: String
        let method: UInt16
        let crc: UInt32
        let csize: UInt64
        let usize: UInt64
        let offset: UInt64
    }

    final class Reader {
        let entries: [Entry]
        /// الفهرس (central directory) مفقود: قُرئت الرؤوس المحلية بالترتيب حتى موضع الانقطاع.
        private(set) var truncated = false
        private let h: FileHandle

        /// tolerant: إن تلف الفهرس أو انقطع الملف تُقرأ الملفات المحلية بالترتيب بدل الرفض.
        static func open(_ url: URL, tolerant: Bool) throws -> Reader {
            do { return try Reader(url: url) } catch {
                guard tolerant else { throw error }
                let h = try FileHandle(forReadingFrom: url)
                let list = scanLocal(h, mapped: try? Data(contentsOf: url, options: .alwaysMapped))
                guard !list.isEmpty else { try? h.close(); throw Broken() }
                return Reader(handle: h, entries: list, truncated: true)
            }
        }

        private init(handle: FileHandle, entries: [Entry], truncated: Bool) {
            h = handle
            self.entries = entries
            self.truncated = truncated
        }

        /// يمشي على الرؤوس المحلية من أول الملف ويتوقف عند أول رأس ناقص.
        static func scanLocal(_ h: FileHandle, mapped: Data? = nil) -> [Entry] {
            guard let size = try? h.seekToEnd() else { return [] }
            var list: [Entry] = []
            var p: UInt64 = 0
            while p + 30 <= size {
                guard (try? h.seek(toOffset: p)) != nil, let l = try? h.read(upToCount: 30), l.count == 30,
                      l.u32(0) == 0x0403_4b50 else { break }
                let flags = l.u16(6), method = l.u16(8)
                var crc = l.u32(14)
                var csize = UInt64(l.u32(18)), usize = UInt64(l.u32(22))
                let nl = UInt64(l.u16(26)), xl = UInt64(l.u16(28))
                guard p + 30 + nl <= size, let nd = try? h.read(upToCount: Int(nl)), nd.count == Int(nl) else { break }
                let name = String(decoding: nd, as: UTF8.self)
                let start = p + 30 + nl + xl
                var next: UInt64
                if flags & 0x08 != 0 {
                    // الحجم بعد البيانات (data descriptor): نبحث عن الواصف الذي يطابق حجمه المسافة إليه،
                    // وإلا نفك الضغط لنعرف أين تنتهي
                    if let m = mapped, let d = descriptorAfter(m, start: Int(start)) {
                        crc = d.crc; csize = d.csize; usize = d.usize
                        next = start + d.csize + UInt64(d.size)
                    } else {
                        #if canImport(Compression)
                        let len = method == 8 ? deflatedLength(h, from: start, size: size) : nil
                        #else
                        let len: UInt64? = nil
                        #endif
                        guard let n = len else { break }
                        var q = start + n
                        guard (try? h.seek(toOffset: q)) != nil, let dd = try? h.read(upToCount: 16), dd.count >= 12 else { break }
                        var o = 0
                        if dd.u32(0) == 0x0807_4b50 { o = 4; guard dd.count == 16 else { break } }
                        crc = dd.u32(o); csize = UInt64(dd.u32(o + 4)); usize = UInt64(dd.u32(o + 8))
                        guard csize == n else { break }
                        q += UInt64(o + 12)
                        next = q
                    }
                } else {
                    next = start + csize
                }
                guard next <= size else { break }
                list.append(Entry(name: name, method: method, crc: crc, csize: csize, usize: usize, offset: p))
                p = next
            }
            return list
        }

        /// واصف البيانات بعد start: توقيعه (اختياري) ثم crc والحجمان، وحجمه المضغوط يساوي المسافة إليه.
        static func descriptorAfter(_ m: Data, start: Int) -> (crc: UInt32, csize: UInt64, usize: UInt64, size: Int)? {
            let base = m.startIndex
            func u32(_ i: Int) -> UInt32 {
                UInt32(m[base + i]) | UInt32(m[base + i + 1]) << 8 | UInt32(m[base + i + 2]) << 16 | UInt32(m[base + i + 3]) << 24
            }
            var q = start
            let n = m.count
            while q + 16 <= n {
                // مع التوقيع
                if m[base + q] == 0x50 && m[base + q + 1] == 0x4b && m[base + q + 2] == 0x07 && m[base + q + 3] == 0x08,
                   Int(u32(q + 8)) == q - start {
                    return (u32(q + 4), UInt64(u32(q + 8)), UInt64(u32(q + 12)), 16)
                }
                // بلا توقيع: يليه رأس محلي أو فهرس
                if q + 16 <= n, Int(u32(q + 4)) == q - start, q + 16 + 4 <= n {
                    let sig = u32(q + 12)
                    if sig == 0x0403_4b50 || sig == 0x0201_4b50 { return (u32(q), UInt64(u32(q + 4)), UInt64(u32(q + 8)), 12) }
                }
                q += 1
            }
            return nil
        }

        #if canImport(Compression)
        /// طول البيانات المضغوطة من موضعها حتى نهاية تيار deflate (nil إن انقطع).
        private static func deflatedLength(_ h: FileHandle, from start: UInt64, size: UInt64) -> UInt64? {
            guard (try? h.seek(toOffset: start)) != nil else { return nil }
            let dstCap = 256 * 1024
            let dst = UnsafeMutablePointer<UInt8>.allocate(capacity: dstCap)
            defer { dst.deallocate() }
            let sp = UnsafeMutablePointer<compression_stream>.allocate(capacity: 1)
            defer { sp.deallocate() }
            guard compression_stream_init(sp, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB) == COMPRESSION_STATUS_OK else { return nil }
            defer { compression_stream_destroy(sp) }
            var used: UInt64 = 0
            var left = size - start
            while left > 0 {
                guard let input = try? h.read(upToCount: Int(min(left, 256 * 1024))), !input.isEmpty else { return nil }
                left -= UInt64(input.count)
                let last = left == 0
                var rest = input.count
                var ended = false
                var failed = false
                input.withUnsafeBytes { (ib: UnsafeRawBufferPointer) in
                    guard let base = ib.bindMemory(to: UInt8.self).baseAddress else { failed = true; return }
                    sp.pointee.src_ptr = base
                    sp.pointee.src_size = input.count
                    repeat {
                        sp.pointee.dst_ptr = dst
                        sp.pointee.dst_size = dstCap
                        let st = compression_stream_process(sp, last ? Int32(COMPRESSION_STREAM_FINALIZE.rawValue) : 0)
                        if st == COMPRESSION_STATUS_ERROR { failed = true; return }
                        if st == COMPRESSION_STATUS_END { ended = true }
                    } while !ended && sp.pointee.dst_size == 0
                    rest = sp.pointee.src_size
                }
                if failed { return nil }
                used += UInt64(input.count - rest)
                if ended { return used }
            }
            return nil
        }
        #endif

        init(url: URL) throws {
            h = try FileHandle(forReadingFrom: url)
            let size = try h.seekToEnd()
            let tail = min(size, 66_000)
            try h.seek(toOffset: size - tail)
            let t = try h.read(upToCount: Int(tail)) ?? Data()
            var eocd = -1
            var i = t.count - 22
            while i >= 0 {
                if t.u32(i) == 0x0605_4b50 { eocd = i; break }
                i -= 1
            }
            guard eocd >= 0 else { throw Broken() }
            let count = Int(t.u16(eocd + 10))
            let cdSize = UInt64(t.u32(eocd + 12))
            let cdOff = UInt64(t.u32(eocd + 16))
            guard cdOff + cdSize <= size else { throw Broken() }
            try h.seek(toOffset: cdOff)
            let cd = try h.read(upToCount: Int(cdSize)) ?? Data()
            var list: [Entry] = []
            var p = 0
            for _ in 0..<count {
                guard p + 46 <= cd.count, cd.u32(p) == 0x0201_4b50 else { throw Broken() }
                let nl = Int(cd.u16(p + 28)), xl = Int(cd.u16(p + 30)), cl = Int(cd.u16(p + 32))
                guard p + 46 + nl <= cd.count else { throw Broken() }
                let name = String(decoding: cd.subdata(in: p + 46 ..< p + 46 + nl), as: UTF8.self)
                list.append(Entry(name: name, method: cd.u16(p + 10), crc: cd.u32(p + 16), csize: UInt64(cd.u32(p + 20)),
                                  usize: UInt64(cd.u32(p + 24)), offset: UInt64(cd.u32(p + 42))))
                p += 46 + nl + xl + cl
            }
            entries = list
        }

        deinit { try? h.close() }

        func entry(_ name: String) -> Entry? { entries.first { $0.name == name } }

        private func dataStart(_ e: Entry) throws -> UInt64 {
            try h.seek(toOffset: e.offset)
            let l = try h.read(upToCount: 30) ?? Data()
            guard l.count == 30, l.u32(0) == 0x0403_4b50 else { throw Broken() }
            return e.offset + 30 + UInt64(l.u16(26)) + UInt64(l.u16(28))
        }

        /// يمرّر المحتوى (بعد فك الضغط) على دفعات.
        func read(_ e: Entry, cancelled: (() -> Bool)? = nil, _ sink: (Data) throws -> Void) throws {
            try h.seek(toOffset: try dataStart(e))
            var left = e.csize
            var crc: UInt32 = 0
            var total: UInt64 = 0
            func emit(_ d: Data) throws {
                crc = Zip.crc32(d, crc)
                total += UInt64(d.count)
                try sink(d)
            }
            switch e.method {
            case 0:
                while left > 0 {
                    if cancelled?() == true { throw Cancelled() }
                    let d = try h.read(upToCount: Int(min(left, 256 * 1024))) ?? Data()
                    if d.isEmpty { throw Broken() }
                    left -= UInt64(d.count)
                    try emit(d)
                }
            case 8:
                #if canImport(Compression)
                try inflate(&left, cancelled: cancelled, emit)
                #else
                throw Broken()
                #endif
            default:
                throw Broken()
            }
            guard total == e.usize, crc == e.crc else { throw Broken() }
        }

        #if canImport(Compression)
        private func inflate(_ left: inout UInt64, cancelled: (() -> Bool)?, _ emit: (Data) throws -> Void) throws {
            let dstCap = 256 * 1024
            let dst = UnsafeMutablePointer<UInt8>.allocate(capacity: dstCap)
            defer { dst.deallocate() }
            let sp = UnsafeMutablePointer<compression_stream>.allocate(capacity: 1)
            defer { sp.deallocate() }
            guard compression_stream_init(sp, COMPRESSION_STREAM_DECODE, COMPRESSION_ZLIB) == COMPRESSION_STATUS_OK else { throw Broken() }
            defer { compression_stream_destroy(sp) }
            var input = Data()
            var finished = false
            while !finished {
                if cancelled?() == true { throw Cancelled() }
                if input.isEmpty && left > 0 {
                    input = try h.read(upToCount: Int(min(left, 256 * 1024))) ?? Data()
                    if input.isEmpty { throw Broken() }
                    left -= UInt64(input.count)
                }
                let last = left == 0
                let consumed: Int = try input.withUnsafeBytes { (ib: UnsafeRawBufferPointer) -> Int in
                    let base = ib.bindMemory(to: UInt8.self).baseAddress
                    sp.pointee.src_ptr = base ?? UnsafePointer(dst)
                    sp.pointee.src_size = input.count
                    sp.pointee.dst_ptr = dst
                    sp.pointee.dst_size = dstCap
                    let st = compression_stream_process(sp, last ? Int32(COMPRESSION_STREAM_FINALIZE.rawValue) : 0)
                    if st == COMPRESSION_STATUS_ERROR { throw Broken() }
                    if st == COMPRESSION_STATUS_END { finished = true }
                    let produced = dstCap - sp.pointee.dst_size
                    if produced > 0 { try emit(Data(bytes: dst, count: produced)) }
                    // لا تقدّم ولا مدخلات: الملف ناقص
                    if !finished && produced == 0 && sp.pointee.src_size == input.count && last { throw Broken() }
                    return input.count - sp.pointee.src_size
                }
                input = consumed >= input.count ? Data() : input.subdata(in: consumed ..< input.count)
            }
        }
        #endif

        /// المحتوى كاملًا في الذاكرة (للملفات الصغيرة)؛ nil إن تجاوز الحد أو تلف.
        func data(_ e: Entry, max: UInt64 = 64 * 1024 * 1024) -> Data? {
            guard e.usize <= max else { return nil }
            var out = Data()
            do { try read(e) { out.append($0) } } catch { return nil }
            return out
        }

        func extract(_ e: Entry, to url: URL, cancelled: (() -> Bool)? = nil, progress: ((UInt64) -> Void)? = nil) throws {
            try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            FileManager.default.createFile(atPath: url.path, contents: nil)
            let out = try FileHandle(forWritingTo: url)
            defer { try? out.close() }
            var n: UInt64 = 0
            try read(e, cancelled: cancelled) { d in
                try out.write(contentsOf: d)
                n += UInt64(d.count)
                progress?(n)
            }
        }
    }
}

private struct Bytes {
    var d = Data()
    mutating func u16(_ v: UInt16) { d.append(UInt8(v & 0xFF)); d.append(UInt8(v >> 8)) }
    mutating func u32(_ v: UInt32) { u16(UInt16(v & 0xFFFF)); u16(UInt16(v >> 16)) }
}

private extension Data {
    func u16(_ i: Int) -> UInt16 { UInt16(self[startIndex + i]) | UInt16(self[startIndex + i + 1]) << 8 }
    func u32(_ i: Int) -> UInt32 { UInt32(u16(i)) | UInt32(u16(i + 2)) << 16 }
}
