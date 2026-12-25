import UIKit
import PDFKit

/// مكان العرض داخل المستند: يعود كما كان حين يُفتح تبويبه من جديد.
struct ReaderPlace: Codable, Equatable {
    var page: Int
    var size: CGSize
    /// التكبير، أو nil = ملء العرض.
    var scale: CGFloat?
    var offset: CGPoint
}

/// ما كان ظاهرًا في عارض مستند، بصورته ومكانه.
struct PagePicture {
    var image: UIImage
    var place: ReaderPlace
    /// حالة المستند لحظة التصوير: إن تغيّر شيء بعدها لا تُعرض.
    var key: String
}

/// صورة لكل مستند مفتوح ضمن حد ثابت للذاكرة: الأحدث بحجمها الكامل، والأقدم مصغّرة.
/// تظهر فور الرجوع إلى التبويب حتى تُرسم صفحته الحية، فلا وميض.
final class PagePictures {
    static let shared = PagePictures()
    static let limit = 96 << 20
    private static let fullOnes = 2
    private(set) var list: [(id: String, pic: PagePicture)] = [] // الأحدث أولًا

    /// صور تُصغَّر الآن: لا تُصغَّر مرتين، وواحدة بعد الأخرى فلا تجتمع نسخها في الذاكرة.
    private var shrinking = Set<ObjectIdentifier>()
    private static let shrinker = DispatchQueue(label: "hamish.pictures", qos: .userInitiated)

    init() {
        NotificationCenter.default.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main) { [weak self] _ in self?.list = [] }
    }

    static func cost(_ i: UIImage) -> Int { Int(i.size.width * i.scale) * Int(i.size.height * i.scale) * 4 }

    func put(_ id: String, _ p: PagePicture) {
        list.removeAll { $0.id == id }
        list.insert((id, p), at: 0)
        trim()
        for (i, e) in list.enumerated() where i >= PagePictures.fullOnes && e.pic.image.scale > 1 { shrink(e.id, e.pic) }
    }

    private func trim() {
        var sum = 0
        list = list.filter { sum += PagePictures.cost($0.pic.image); return sum <= PagePictures.limit }
    }

    private func shrink(_ id: String, _ p: PagePicture) {
        let key = ObjectIdentifier(p.image)
        guard shrinking.insert(key).inserted else { return }
        let f = UIGraphicsImageRendererFormat()
        f.scale = 1
        f.opaque = true
        PagePictures.shrinker.async {
            let small = UIGraphicsImageRenderer(size: p.image.size, format: f).image { _ in p.image.draw(in: CGRect(origin: .zero, size: p.image.size)) }
            DispatchQueue.main.async { [weak self] in
                guard let self else { return }
                self.shrinking.remove(key)
                guard let i = self.list.firstIndex(where: { $0.id == id && $0.pic.image === p.image }) else { return }
                self.list[i].pic.image = small
            }
        }
    }

    func drop(_ id: String) { list.removeAll { $0.id == id } }

    /// الصورة إن لم يتغيّر شيء مما فيها.
    func get(_ s: DocSession) -> PagePicture? {
        s.loadPicture()
        guard let p = list.first(where: { $0.id == s.id })?.pic, p.key == s.pictureKey, p.place == s.place else { return nil }
        return p
    }
}

/// صورة آخر ما ظهر من كل مستند، محفوظة على الجهاز: تظهر فور فتحه. بصمة ملفاته في اسمها، فأي تغيير بعدها يلغيها.
/// لا صورة لمستند مقفل.
enum LastPage {
    private static let keep = 40
    static var folder: URL { FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("lastpage", isDirectory: true) }

    private static func files(_ id: String) -> [URL] {
        ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []).filter { $0.lastPathComponent.hasPrefix(id + "@") }
    }

    /// بصمة ملف المستند وبياناته (كل حفظ للكتابة يحفظ البيانات معها) ومظهر التطبيق.
    private static func name(_ id: String, _ look: String) -> String {
        var h = StableHash()
        for u in [Repository.shared.pdfURL(id), Repository.shared.dataURL(id)] {
            let a = try? FileManager.default.attributesOfItem(atPath: u.path)
            h.add(((a?[.modificationDate] as? Date)?.timeIntervalSince1970 ?? 0).description)
            h.add(((a?[.size] as? NSNumber)?.intValue ?? 0).description)
        }
        h.add(look)
        return "\(id)@\(String(h.value, radix: 16))"
    }

    private static func allowed(_ id: String) -> Bool { AppController.shared.library.first { $0.id == id }?.locked == false }

    static func drop(_ id: String) { files(id).forEach { try? FileManager.default.removeItem(at: $0) } }

    /// من الخيط الرئيسي، بعد طلب حفظ المستند: الكتابة على القرص بعد ما سبقها في الطابور.
    static func save(_ id: String, _ p: PagePicture, look: String) {
        guard allowed(id), p.place.scale == nil else { return }
        Repository.io.async {
            let fm = FileManager.default
            let base = name(id, look)
            let img = folder.appendingPathComponent(base + ".jpg")
            guard let jpg = p.image.jpegData(compressionQuality: 0.85), let at = try? JSONEncoder().encode(p.place) else { return }
            try? fm.createDirectory(at: folder, withIntermediateDirectories: true)
            drop(id)
            try? jpg.write(to: img, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            try? at.write(to: folder.appendingPathComponent(base + ".json"), options: .atomic)
            // قُفل أو حُذف أثناء ذلك: لا تبقى صورته
            DispatchQueue.main.async { if !allowed(id) { Repository.io.async { drop(id) } } }
            let all = ((try? fm.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.contentModificationDateKey])) ?? [])
                .map { ($0, (try? $0.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate) ?? .distantPast) }
                .sorted { $0.1 > $1.1 }
            for (u, _) in all.dropFirst(keep * 2) { try? fm.removeItem(at: u) }
        }
    }

    static func load(_ id: String, look: String) -> (UIImage, ReaderPlace)? {
        guard allowed(id) else { return nil }
        let base = folder.appendingPathComponent(name(id, look)).path
        guard let d = FileManager.default.contents(atPath: base + ".json"), let at = try? JSONDecoder().decode(ReaderPlace.self, from: d),
              let j = FileManager.default.contents(atPath: base + ".jpg"), let img = UIImage(data: j, scale: 1), at.size.width > 0 else { return nil }
        guard let cg = img.cgImage else { return nil }
        return (UIImage(cgImage: cg, scale: CGFloat(cg.width) / at.size.width, orientation: .up), at)
    }
}

extension DocSession {
    /// ألوان ما حول الصفحة والقراءة الليلية.
    static var pictureLook: String { "\(ThemeState.light)|\(AppController.shared.nightPages)" }

    /// كل ما يظهر في صورة العارض: إن تغيّر فالصورة قديمة.
    var pictureKey: String {
        "\(DocSession.pictureLook)|\(dataVersion)|\(inkTick)|\(pagesVersion)|\(searchHits.count)|\(searchIndex)"
    }

    /// يصوّر العارض الظاهر (إن كان ظاهرًا) قبل مغادرته.
    func takePicture() {
        guard !isMap, let (img, at) = captureHook?() else { return }
        pictureTried = true
        place = at
        PagePictures.shared.put(id, PagePicture(image: img, place: at, key: pictureKey))
    }

    /// آخر صورة إلى القرص: عند الإغلاق أو الخروج من التطبيق.
    func keepPicture() {
        // تحديد أو بحث مفتوح لا يعود مع المستند
        guard searchHits.isEmpty, textSel == nil, wordSel == nil, lassoSel == nil, selectedImage == nil, selectedBox == nil, selectedNote == nil,
              let p = PagePictures.shared.get(self) else { return }
        LastPage.save(id, p, look: DocSession.pictureLook)
    }

    /// أول ظهور للمستند منذ فتحه: صورته المحفوظة من قبل.
    func loadPicture() {
        if pictureTried { return }
        pictureTried = true
        guard !isMap, let (img, at) = LastPage.load(id, look: DocSession.pictureLook), at.page == currentPage else { return }
        place = at
        PagePictures.shared.put(id, PagePicture(image: img, place: at, key: pictureKey))
    }
}
