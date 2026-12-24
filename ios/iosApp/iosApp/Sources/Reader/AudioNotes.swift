import SwiftUI
import AVFoundation
import Vision

/// تسجيل المحاضرة: كل ما يُكتب أثناء التسجيل مربوط بلحظته (وقت كتابة الخط).
final class AudioNotes: NSObject, ObservableObject, AVAudioPlayerDelegate {
    static let shared = AudioNotes()

    @Published private(set) var recordingDoc: String? = nil
    @Published private(set) var elapsed: Int64 = 0
    @Published var playing: (String, AudioRec)? = nil
    @Published var position: TimeInterval = 0
    @Published var isPaused = false
    /// نافذة التسجيل العائمة: مكانها وطيّها ما دام التطبيق يعمل.
    @Published var windowPos: CGPoint? = nil
    @Published var windowCollapsed = false
    /// التنبيه قبل أول تسجيل (مرة واحدة): المستند الذي ينتظره.
    @Published var noticeFor: DocSession? = nil
    /// مستوى الصوت الحيّ (كائن منفصل: يتغير عشر مرات في الثانية ولا يعيد رسم غير المؤشر).
    let meter = SoundMeter()

    private var recorder: AVAudioRecorder?
    private var player: AVAudioPlayer?
    private var startedAt: Int64 = 0
    private var file = ""
    private var timer: Timer?
    private var meterTimer: Timer?
    /// المستند الذي يُسجَّل له (قد يُغلق تبويبه قبل إيقاف التسجيل).
    private var recDocId: String?
    private var interruption: NSObjectProtocol?

    /// زر الميكروفون: يبدأ التسجيل فورًا، وأثناء التسجيل يفتح نافذته. قبل أول تسجيل فقط يظهر التنبيه.
    func toggleFromButton(_ s: DocSession) {
        if recordingDoc != nil {
            windowCollapsed = false
        } else if !UserDefaults.standard.bool(forKey: "record_notice_seen") {
            noticeFor = s
        } else {
            start(s)
        }
    }

    func acceptNotice() {
        guard let s = noticeFor else { return }
        UserDefaults.standard.set(true, forKey: "record_notice_seen")
        noticeFor = nil
        start(s)
    }

    /// هل تظهر نافذة التسجيل في هذا المستند؟ مع الشاشة المقسومة تظهر مرة واحدة: في مستند التسجيل إن كان ظاهرًا، وإلا في النشط.
    static func showsWindow(_ id: String, recording: String?, active: String?, split: String?) -> Bool {
        guard let rec = recording else { return false }
        let visible = [active, split].compactMap { $0 }
        return visible.contains(rec) ? id == rec : id == active
    }

    func start(_ s: DocSession) {
        AVAudioSession.sharedInstance().requestRecordPermission { ok in
            DispatchQueue.main.async {
                guard ok else {
                    AppController.shared.say(.error, L("اسمح باستخدام الميكروفون من إعدادات الجهاز", "Allow microphone access in the device settings"))
                    return
                }
                self.begin(s)
            }
        }
    }

    private func begin(_ s: DocSession) {
        guard recorder == nil else { windowCollapsed = false; return }
        stopPlayback()
        let av = AVAudioSession.sharedInstance()
        try? av.setCategory(.playAndRecord, mode: .spokenAudio, options: [.defaultToSpeaker, .allowBluetooth])
        try? av.setActive(true)
        file = "rec-\(UUID().uuidString).m4a"
        let url = Repository.shared.mediaDir(s.id).appendingPathComponent(file)
        let settings: [String: Any] = [
            AVFormatIDKey: Int(kAudioFormatMPEG4AAC), AVSampleRateKey: 32000, AVNumberOfChannelsKey: 1,
            AVEncoderAudioQualityKey: AVAudioQuality.medium.rawValue
        ]
        guard let r = try? AVAudioRecorder(url: url, settings: settings), r.prepareForMetering(), r.record() else {
            AppController.shared.say(.error, L("تعذر بدء التسجيل", "Could not start recording"))
            return
        }
        recorder = r
        recDocId = s.id
        recordingDoc = s.id
        windowCollapsed = false
        startMeter { [weak r] in
            guard let r = r else { return 0 }
            r.updateMeters()
            return SoundMeter.level(db: r.peakPower(forChannel: 0))
        }
        // مكالمة أو تطبيق آخر أخذ الميكروفون: يُحفظ ما سُجّل حتى تلك اللحظة
        if interruption == nil {
            interruption = NotificationCenter.default.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
                guard let raw = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                      AVAudioSession.InterruptionType(rawValue: raw) == .began else { return }
                self?.stop()
            }
        }
        startedAt = nowMs()
        elapsed = 0
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            guard let self = self else { return }
            self.elapsed = nowMs() - self.startedAt
        }
    }

    private func startMeter(_ read: @escaping () -> CGFloat) {
        meter.reset()
        meterTimer?.invalidate()
        meterTimer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in self?.meter.push(read()) }
    }

    /// للعرض التجريبي في المحاكي (بلا ميكروفون): نافذة التسجيل كما تظهر أثناء تسجيل حقيقي.
    func demoRecording(_ id: String) {
        recordingDoc = id
        elapsed = 754_000
        windowCollapsed = false
        var k = 0.0
        startMeter { k += 1; return CGFloat(0.45 + 0.35 * sin(k * 0.9) * cos(k * 0.37)) }
    }
    func demoPlayback(_ id: String, _ rec: AudioRec) {
        playing = (id, rec)
        position = 83
    }

    func stop() {
        guard let r = recorder else { return }
        // المدة من المسجّل نفسه (لا من الساعة) حتى لا تختل إن توقف التسجيل لحظة
        let recorded = Int64(r.currentTime * 1000)
        r.stop()
        timer?.invalidate()
        meterTimer?.invalidate()
        let rec = AudioRec(id: UUID().uuidString, start: startedAt, durationMs: recorded > 500 ? recorded : nowMs() - startedAt, file: file)
        let docId = recDocId
        recorder = nil
        recordingDoc = nil
        recDocId = nil
        // أقصر من ثانية ونصف (ضغطة بالخطأ): يُهمل
        if rec.durationMs < 1500 {
            if let id = docId { try? FileManager.default.removeItem(at: Repository.shared.mediaDir(id).appendingPathComponent(file)) }
            return
        }
        var saved = false
        if let id = docId {
            let app = AppController.shared
            if let s = app.tabs.first(where: { $0.id == id }) {
                s.edit { $0.recordings.append(rec) }
                s.flush()
                saved = true
            } else if app.entry(id) != nil {
                // التبويب أُغلق أثناء التسجيل: يُضاف التسجيل إلى ملف المستند مباشرة
                Repository.io.sync { saved = Repository.shared.updateData(id) { $0.recordings.append(rec) } }
            }
        }
        if saved {
            AppController.shared.say(.done, L("حُفظ التسجيل في تبويب التسجيلات", "Saved in the Recordings tab"))
        } else {
            AppController.shared.say(.error, L("تعذر حفظ التسجيل في المستند", "Couldn’t save the recording to the document"))
        }
    }

    func play(_ s: DocSession, _ rec: AudioRec, at offset: TimeInterval = 0) {
        guard recorder == nil else {
            AppController.shared.say(.error, L("أوقف التسجيل أولًا لتستمع", "Stop the recording first to listen"))
            return
        }
        stopPlayback()
        let url = Repository.shared.mediaDir(s.id).appendingPathComponent(rec.file)
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio)
        guard let p = try? AVAudioPlayer(contentsOf: url) else {
            AppController.shared.say(.error, L("تعذر تشغيل التسجيل", "Could not play the recording"))
            return
        }
        p.delegate = self
        p.currentTime = max(0, min(p.duration - 0.5, offset))
        p.play()
        player = p
        position = p.currentTime
        playing = (s.id, rec)
        isPaused = false
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { [weak self] _ in
            self?.position = self?.player?.currentTime ?? 0
        }
    }

    func togglePause() {
        guard let p = player else { return }
        if p.isPlaying { p.pause(); isPaused = true } else { p.play(); isPaused = false }
    }

    func seekBy(_ d: TimeInterval) {
        guard let p = player else { return }
        seek(min(max(0, p.currentTime + d), max(0, p.duration - 0.2)))
    }

    func seek(_ t: TimeInterval) {
        player?.currentTime = t
        position = t
    }

    var duration: TimeInterval { player?.duration ?? 0 }

    func stopPlayback() {
        player?.stop()
        player = nil
        if recorder == nil { timer?.invalidate() }
        playing = nil
        isPaused = false
        position = 0
    }

    func delete(_ s: DocSession, _ rec: AudioRec) {
        if playing?.1.id == rec.id { stopPlayback() }
        try? FileManager.default.removeItem(at: Repository.shared.mediaDir(s.id).appendingPathComponent(rec.file))
        s.edit { $0.recordings.removeAll { $0.id == rec.id } }
    }

    func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        DispatchQueue.main.async { self.stopPlayback() }
    }

    /// يبدأ التشغيل من لحظة كتابة أحدث خط في الصفحة الحالية.
    func playFromInk(_ s: DocSession) {
        guard let pid = s.pageId(s.currentPage), let last = s.drawing(for: pid).strokes.last else { return }
        let t = last.t
        if let rec = s.data.recordings.first(where: { t >= $0.start && t <= $0.start + $0.durationMs }) {
            play(s, rec, at: TimeInterval(t - rec.start) / 1000 - 2)
        } else {
            AppController.shared.say(.done, L("لم يُكتب هذا أثناء تسجيل", "This wasn’t written during a recording"))
        }
    }
}

/// تحويل الكتابة اليدوية في الصفحة الحالية إلى نص (Vision على الجهاز).
struct HandwritingSheet: View {
    @ObservedObject var session: DocSession
    var lassoOnly = false
    @EnvironmentObject var app: AppController
    @State private var text = ""
    @State private var busy = true
    @State private var removeInk = true
    @State private var source: [InkStroke] = []
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        SheetScaffold(title: L("تحويل الكتابة إلى نص", "Handwriting to text")) {
            VStack(alignment: .leading, spacing: 12) {
                if busy {
                    ProgressView().frame(maxWidth: .infinity).padding(30)
                } else if text.isEmpty {
                    Text(L("لم يُعثر على كتابة واضحة في هذه الصفحة.", "No clear handwriting was found on this page.")).font(Fonts.sans(14)).foregroundColor(Palette.textSecondary)
                } else {
                    TextEditor(text: $text).font(Fonts.sans(16)).frame(minHeight: 200).scrollContentBackground(.hidden)
                        .padding(8).background(RoundedRectangle(cornerRadius: 12).fill(Palette.surface)).roundedBorder(Palette.divider, radius: 12)
                    // كما في أندرويد: «إدراج كنص» في مكان الكتابة، مع حذف الكتابة اليدوية بعد الإدراج
                    Toggle(isOn: $removeInk) { Text(L("حذف الكتابة اليدوية بعد الإدراج", "Remove the handwriting after inserting")).font(Fonts.sans(13)) }
                        .tint(Palette.navy)
                    HStack {
                        NavyButton(label: L("نسخ", "Copy"), filled: false) { UIPasteboard.general.string = text; app.say(.done, L("تم النسخ", "Copied")) }
                        Spacer()
                        NavyButton(label: L("إدراج كنص", "Insert as text")) { insert(); dismiss() }
                    }
                }
            }
            .padding(.horizontal, 22).padding(.bottom, 20)
        }
        .environment(\.colorScheme, .light)
        .onAppear(perform: recognize)
    }

    /// يضع النص مكان الكتابة (بخط وحجم يناسبانها)، ويحذف الكتابة إن طُلب، خطوةً واحدة في التراجع.
    private func insert() {
        guard let pid = session.pageId(session.currentPage), !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        let page = session.currentPage
        let lines = text.components(separatedBy: "\n").filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        let alive = session.aliveStrokes(pid, source)
        if alive.isEmpty {
            let size = session.pageSize(page)
            session.upsertBox(TextBox(id: UUID().uuidString, page: pid, x: size.width * 0.08, y: size.height * 0.08,
                                      w: size.width * 0.84, text: text, size: max(12, size.width * 0.026)))
            return
        }
        let f = session.fitText(page: page, strokes: alive, lines: lines, font: "", snap: false)
        let color = alive.first.map { $0.color } ?? 0xFF1A2230
        let box = TextBox(id: UUID().uuidString, page: pid, x: f.x, y: f.y, w: f.w, text: lines.joined(separator: "\n"), color: color, size: f.size)
        if removeInk { session.inkToTextBox(pageId: pid, strokes: alive, box: box) } else { session.upsertBox(box) }
    }

    private func recognize() {
        guard let pid = session.pageId(session.currentPage) else { busy = false; return }
        let d = lassoOnly ? (session.lassoDrawing() ?? InkDrawing()) : session.drawing(for: pid)
        guard !d.strokes.isEmpty else { busy = false; return }
        source = d.strokes.filter(HandwritingWords.eligible)
        Task { @MainActor in
            text = await HandwritingReader.read(d.strokes, lang: nil).joined(separator: "\n")
            busy = false
        }
    }
}
