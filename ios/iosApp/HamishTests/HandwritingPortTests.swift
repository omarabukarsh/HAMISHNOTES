import XCTest
@testable import Hamish

/// تقسيم خط اليد إلى أسطر وكلمات (نفس HandwritingLayoutTest وCloseHandwrittenLinesTest في أندرويد).
final class HandwritingPortTests: XCTestCase {
    private var next = 0

    private func ink(_ p: [(CGFloat, CGFloat)]) -> HwInk {
        next += 1
        return HwInk(id: next, pts: p.map { CGPoint(x: $0.0, y: $0.1) })
    }

    /// خط من (x0, top) إلى (x1, bottom): اتجاه رسمه من x0 إلى x1.
    private func st(_ x0: CGFloat, _ x1: CGFloat, _ top: CGFloat, _ bottom: CGFloat) -> HwInk {
        let mx: CGFloat = (x0 + x1) / 2, my: CGFloat = (top + bottom) / 2
        return ink([(x0, top), (mx, bottom), (x1, my)])
    }
    private func count(_ l: HandwritingLayout.Line) -> Int { l.runs.map { $0.words.count }.reduce(0, +) }
    private func en(_ l: CGFloat, _ top: CGFloat = 0.10) -> [HwInk] { [st(l, l + 0.03, top, top + 0.03), st(l + 0.035, l + 0.06, top, top + 0.03)] }
    private func ar(_ r: CGFloat, _ top: CGFloat = 0.10) -> [HwInk] { [st(r, r - 0.03, top, top + 0.03), st(r - 0.035, r - 0.06, top, top + 0.03)] }
    private func lines(_ s: [HwInk], _ lang: Int, rtl: Bool) -> [HandwritingLayout.Line] { HandwritingLayout.lines(s, lang: lang, defaultRtl: rtl) }

    func testEnglishLineSplitsIntoWordsLeftToRight() {
        let l = lines(en(0.10) + en(0.20) + en(0.30), 2, rtl: true)
        XCTAssertEqual(l.count, 1)
        XCTAssertEqual(l[0].runs.count, 1)
        XCTAssertFalse(l[0].runs[0].rtl)
        XCTAssertEqual(l[0].runs[0].words.map { $0.l }, [0.10, 0.20, 0.30])
    }

    func testArabicWordIsDetectedFromRightToLeftWriting() {
        let run = lines(ar(0.60) + ar(0.50), 2, rtl: false)[0].runs[0]
        XCTAssertTrue(run.rtl)
        XCTAssertGreaterThan(run.words[0].r, run.words[1].r)
    }

    func testEnglishTermInsideArabicLineGetsItsOwnRun() {
        let runs = lines(ar(0.80) + ar(0.70) + en(0.40), 2, rtl: true)[0].runs
        XCTAssertEqual(runs.map { $0.rtl }, [true, false])
        XCTAssertEqual(runs.map { $0.words.count }, [2, 1])
    }

    func testTokensMapFromTheRightAndBrokenPartsJoin() {
        let run = lines(ar(0.80) + ar(0.71) + ar(0.50), 0, rtl: true)[0].runs[0]
        XCTAssertEqual(run.words.count, 3)
        let p = HandwritingLayout.assign(run, "الأكل بساعة")!
        XCTAssertEqual(p.map { $0.1 }, ["الأكل", "بساعة"])
        XCTAssertTrue(p[0].0.l < 0.70 && p[0].0.r >= 0.80)
        XCTAssertNil(HandwritingLayout.assign(lines(en(0.1), 1, rtl: false)[0].runs[0], "two words"))
    }

    func testDotAboveTheWordStaysOnItsLine() {
        XCTAssertEqual(InkLines.lines(en(0.10) + en(0.20) + [st(0.215, 0.218, 0.085, 0.089)]).count, 1)
        XCTAssertEqual(InkLines.lines(en(0.10) + en(0.10, 0.16)).count, 2)
        // كلمة صغيرة بعيدة أفقيًا عن السطر تبقى سطرًا مستقلًا
        XCTAssertEqual(InkLines.lines(en(0.10) + [st(0.80, 0.81, 0.02, 0.025)]).count, 2)
    }

    func testTallScribbleAndLongTailsDoNotGlueLines() {
        var all: [HwInk] = []
        for k in 0..<3 { for i in 0..<6 { all += en(0.1 + CGFloat(i) * 0.1, 0.10 + CGFloat(k) * 0.05) } }
        for i in 0..<3 { let x: CGFloat = 0.163 + CGFloat(i) * 0.2; all.append(st(x, x + 0.007, 0.11, 0.165)) }
        for i in 0..<5 { let x: CGFloat = 0.80 + CGFloat(i) * 0.01; all.append(st(x, x + 0.03, 0.08, 0.27)) }
        let text = lines(all, 1, rtl: false).filter { count($0) >= 5 }
        XCTAssertEqual(text.count, 3)
        for l in text {
            let ws = l.runs.flatMap { $0.words }
            XCTAssertLessThan(ws.map { $0.b }.max()! - ws.map { $0.t }.min()!, 0.08)
        }
    }

    func testDrawnBulletIsNotALetter() {
        let l = lines([st(0.05, 0.055, 0.112, 0.117)] + en(0.10) + en(0.20), 1, rtl: false)
        XCTAssertEqual(l.count, 1)
        XCTAssertNotNil(l[0].bullet)
        XCTAssertEqual(count(l[0]), 2)
        // نقطة نهاية الجملة تبقى مع كلامها
        XCTAssertNil(lines(en(0.10) + en(0.20) + [st(0.30, 0.303, 0.127, 0.130)], 1, rtl: false)[0].bullet)
    }

    func testScratchedOutStrokeIsNotRead() {
        let zig = ink((0...40).map { i -> (CGFloat, CGFloat) in
            let y: CGFloat = i % 2 == 0 ? 0.09 : 0.15
            return (0.4 + CGFloat(i) * 0.002, y)
        })
        let l = lines(en(0.1) + en(0.2) + [zig], 1, rtl: false)
        XCTAssertEqual(l.flatMap { $0.runs.flatMap { $0.words } }.count, 2)
    }

    // ---------- صفحة حقيقية ----------

    private func box(_ l: CGFloat, _ t: CGFloat, _ r: CGFloat, _ b: CGFloat, _ cy: CGFloat) -> HwInk {
        // نقاط على طرفي الحدود، وبقيتها عند متوسط ارتفاع الخط
        let mid: CGFloat = min(b, max(t, (cy * 8 - t - b) / 6))
        var p: [(CGFloat, CGFloat)] = [(l, t)]
        for i in 1...6 { p.append((l + (r - l) * CGFloat(i) / 7, mid)) }
        p.append((r, b))
        return ink(p)
    }

    private func page() -> [(HwInk, String)] {
        Self.measured.split(separator: ",").compactMap { row in
            let f = row.split(whereSeparator: { $0.isWhitespace })
            guard f.count == 6 else { return nil }
            let v = f.prefix(5).map { CGFloat(Double($0)!) / 2000 }
            return (box(v[0], v[1], v[2], v[3], v[4]), String(f[5]))
        }
    }

    private func words(_ s: [HwInk]) -> [OcrWord] {
        HandwritingLayout.evenHeights(lines(s, 1, rtl: false).enumerated().flatMap { i, line in
            line.runs.flatMap { $0.words }.map { HandwritingLayout.toWord($0, "word", i) }
        })
    }

    func testRealPageEveryLineIsSeparate() {
        let text = page().filter { $0.1 != "black" }.map { $0.0 }
        let found = InkLines.lines(text).prefix(5).map { l -> String in
            let t: CGFloat = l.map { $0.t }.min()! * 2000, b: CGFloat = l.map { $0.b }.max()! * 2000
            return "\(Int(t.rounded()))-\(Int(b.rounded()))"
        }
        XCTAssertEqual(found, ["468-577", "645-739", "797-895", "874-968", "1045-1138"])
    }

    func testHighlightOverOneLineMarksThatLineOnly() {
        let w = words(page().map { $0.0 })
        let strokes: [(CGFloat, CGFloat, CGFloat)] = [(505, 170, 1570), (678, 225, 1230), (838, 225, 1740), (922, 215, 1685), (1083, 205, 1260)]
        for (y, l, r) in strokes {
            // خط هايلايتر يتموّج قليلًا
            let pts = (0...40).map { i -> RelPt in
                let wave: CGFloat = i % 2 == 0 ? 8 : -8
                let x: CGFloat = l + (r - l) * CGFloat(i) / 40
                return RelPt(x: x / 2000, y: (y + wave) / 2000)
            }
            let rects = TextLayout.rectsFor(w, TextLayout.wordsUnder(w, pts, band: 0.024))
            XCTAssertEqual(rects.count, 1, "y=\(y)")
            guard let m = rects.first else { continue }
            XCTAssertLessThan((m.b - m.t) * 2000, 125)
            XCTAssertTrue(m.t * 2000 < y - 20 && m.b * 2000 > y + 15, "y=\(y)")
            XCTAssertTrue(m.l * 2000 <= l + 5 && m.r * 2000 >= r - 5, "y=\(y)")
        }
    }

    func testSlantedLineStaysOneLine() {
        func slanted(_ y: CGFloat) -> [HwInk] {
            (0..<30).map { i -> HwInk in
                let x: CGFloat = 0.1 + CGFloat(i) * 0.025
                let t: CGFloat = y + CGFloat(i) * 0.0025
                let tail: CGFloat = i % 5 == 0 ? 0.012 : 0
                return box(x, t, x + 0.018, t + 0.02 + tail, t + 0.01 + tail * 0.4)
            }
        }
        XCTAssertEqual(InkLines.lines(slanted(0.1) + slanted(0.15)).map { $0.count }, [30, 30])
    }

    func testArabicDotsGoToTheirOwnLine() {
        func word(_ r: CGFloat, _ t: CGFloat) -> HwInk { box(r - 0.07, t, r, t + 0.035, t + 0.02) }
        let first: [HwInk] = [word(0.9, 0.10), word(0.8, 0.10), word(0.7, 0.10), box(0.75, 0.139, 0.754, 0.142, 0.1405)]
        let second: [HwInk] = [word(0.9, 0.152), word(0.8, 0.152), word(0.7, 0.152), box(0.85, 0.147, 0.855, 0.150, 0.1485)]
        XCTAssertEqual(InkLines.lines(first + second), [first, second])
    }

    func testOnlyDotsDoNotLoop() {
        XCTAssertEqual(InkLines.lines((1...5).map { ink([(CGFloat($0) * 0.1, 0.2)]) }).count, 1)
        XCTAssertTrue(InkLines.lines([]).isEmpty)
    }

    func testPrintedTableCellsStillSplit() {
        func rects(_ hand: Bool) -> Int {
            TextLayout.rectsFor([OcrWord(text: "x", l: 0.1, t: 0.1, r: 0.2, b: 0.12, line: 0, hand: hand),
                                 OcrWord(text: "x", l: 0.24, t: 0.1, r: 0.3, b: 0.12, line: 0, hand: hand)], [0, 1]).count
        }
        XCTAssertEqual(rects(false), 2)
        XCTAssertEqual(rects(true), 1)
    }

    /// مقيسة بالبكسل (عرضها 2000): يسار، أعلى، يمين، أسفل، متوسط الارتفاع، اللون.
    private static let measured = """
        1142 468 1159 485 477.7 red,1185 480 1200 491 485.9 red,1601 476 1609 500 488.6 red,1584 481 1594 501 491.2 red,1226 472 1248 520 494.0 red,
        1462 473 1486 519 496.9 red,1360 479 1364 515 497.2 red,340 493 354 503 498.9 blue,1307 474 1326 521 499.0 red,876 471 909 523 499.7 blue,
        517 479 547 531 500.5 blue,918 490 936 518 500.8 blue,1333 489 1350 521 502.3 red,1203 489 1224 518 502.4 red,1368 489 1390 518 502.5 red,
        939 478 966 521 503.3 blue,571 485 578 521 504.5 blue,321 488 329 520 505.2 blue,356 481 416 521 506.7 blue,971 495 1018 520 506.9 blue,
        1188 499 1192 515 507.3 red,696 492 706 525 508.5 blue,712 496 733 524 508.5 blue,1535 494 1576 537 510.4 red,1249 493 1304 525 510.4 red,
        166 493 190 532 512.3 blue,296 500 313 529 514.0 blue,549 497 566 530 514.1 blue,615 500 632 527 515.4 blue,266 503 286 532 515.9 blue,
        195 504 216 530 518.0 blue,736 503 756 530 518.4 blue,1495 492 1524 545 521.0 red,640 495 687 549 521.3 blue,218 502 263 563 527.5 blue,
        578 498 609 552 528.4 blue,1024 492 1055 577 533.1 blue,722 660 732 671 665.4 green,137 655 163 679 667.3 red,220 645 248 691 668.7 green,
        1190 645 1236 689 670.0 green,264 646 288 689 671.6 green,252 663 265 687 672.2 green,538 656 545 689 672.5 green,1155 663 1166 688 673.8 green,
        867 664 882 691 674.7 green,625 646 662 696 676.6 green,832 656 857 698 676.7 green,1096 661 1148 691 677.0 green,410 665 422 693 677.1 green,
        1009 652 1039 695 677.6 green,571 667 577 688 677.7 green,495 665 514 695 679.0 green,293 664 327 695 680.0 green,517 668 534 695 680.4 green,
        604 667 624 695 680.5 green,422 664 438 694 680.6 green,970 669 1006 695 681.4 green,884 670 917 697 681.5 green,733 671 748 695 682.1 green,
        549 671 569 694 682.2 green,722 679 726 690 684.5 green,577 668 599 726 696.9 green,1155 669 1190 730 700.9 green,317 668 354 739 706.7 green,
        1206 812 1219 847 826.1 green,1340 802 1357 852 827.4 green,223 807 247 856 830.3 green,638 814 649 849 831.8 green,628 813 633 852 832.8 green,
        1527 820 1558 848 832.9 red,1715 797 1747 868 834.0 red,1371 806 1408 853 835.1 green,1595 813 1627 853 835.5 red,879 816 903 854 835.6 green,
        974 817 982 854 836.1 green,150 824 163 847 836.2 red,986 814 996 859 837.5 green,1115 818 1131 855 837.8 green,1222 824 1235 856 838.3 green,
        782 814 819 859 838.5 green,1553 828 1588 850 838.9 red,251 829 265 851 839.0 green,566 818 599 855 839.5 green,266 807 317 859 839.6 green,
        914 828 973 855 841.0 green,659 823 709 863 841.6 green,434 822 491 859 843.2 green,1628 828 1646 859 843.8 red,411 824 428 859 843.9 green,
        1048 830 1065 856 844.7 green,491 829 506 859 844.8 green,602 833 618 855 846.1 green,659 843 663 852 847.9 green,1066 832 1109 886 856.7 green,
        312 832 340 895 865.1 green,1214 893 1231 900 896.2 blue,507 874 552 934 896.9 blue,1319 889 1336 933 910.9 blue,1068 909 1078 918 913.4 blue,
        212 893 248 939 916.9 red,431 879 479 954 918.1 red,1574 901 1594 943 918.3 blue,1619 901 1625 934 918.5 blue,1344 891 1370 940 918.5 blue,
        540 899 572 933 919.2 blue,657 891 689 941 919.9 blue,1653 902 1689 943 919.9 blue,274 893 293 941 920.3 red,1094 897 1131 936 921.2 blue,
        692 904 710 938 921.5 blue,1596 906 1612 940 921.9 blue,1453 892 1510 942 922.2 blue,1044 911 1060 937 922.2 blue,253 908 268 941 923.4 red,
        1436 910 1451 940 923.4 blue,1203 905 1243 939 923.5 blue,941 911 1040 936 923.8 blue,755 897 815 942 923.8 blue,1628 908 1646 938 923.8 blue,
        918 909 937 938 924.6 blue,297 895 346 942 925.0 red,1078 917 1089 933 925.9 blue,1419 915 1425 939 926.7 blue,1136 916 1154 942 927.8 blue,
        1065 927 1069 935 931.2 blue,351 915 370 944 931.7 red,573 911 602 968 940.2 blue,1369 958 1599 1126 1055.6 black,200 1045 222 1092 1069.8 blue,
        231 1046 272 1091 1072.2 blue,136 1062 149 1087 1074.4 red,393 1054 426 1100 1079.1 blue,347 1062 362 1095 1080.7 blue,576 1062 594 1102 1081.0 blue,
        699 1055 725 1107 1081.3 blue,1008 1050 1057 1103 1083.3 red,534 1070 569 1097 1083.5 blue,1063 1071 1095 1101 1085.0 red,
        1222 1060 1266 1105 1086.0 red,731 1071 749 1107 1086.2 blue,1169 1073 1193 1099 1086.4 red,1198 1078 1216 1104 1090.8 red,
        755 1068 826 1138 1095.1 blue,1099 1070 1119 1135 1099.2 red,356 1071 393 1128 1103.1 blue,826 1069 868 1136 1105.2 blue,
        609 1192 665 1274 1232.4 green,213 1220 229 1263 1239.3 red,158 1208 202 1272 1240.0 red,670 1223 686 1266 1240.1 green,692 1203 728 1267 1241.9 green,
        737 1227 765 1270 1246.8 green,280 1217 357 1273 1247.4 red,769 1230 794 1268 1248.7 green,399 1219 569 1289 1254.9 red,
        """
}
