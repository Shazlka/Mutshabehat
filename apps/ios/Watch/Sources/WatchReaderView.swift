import SwiftUI

/// Continuous vertical Quran text. The Digital Crown scrolls it; a tap toggles hands-free auto-scroll,
/// and the Crown then changes its speed. The last position is saved and reopened.
struct WatchReaderView: View {
    let quran: QuranText
    @Bindable var settings: ReaderSettings

    @State private var scroll = ScrollPosition(idType: String.self)
    @State private var offsetY: CGFloat = 0
    @State private var autoOn = false
    @State private var showMenu = false
    @State private var crown = 0.0
    @Environment(\.isLuminanceReduced) private var dimmed

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 10) {
                ForEach(quran.surahs) { surah in
                    Text(surah.name)
                        .font(.headline)
                        .foregroundStyle(.yellow)
                        .padding(.top, 12)
                    if surah.n != 1 && surah.n != 9, let basmala = quran.basmala {
                        Text(basmala)
                            .font(.custom("KFGQPCUthmanicScriptHAFS", size: settings.fontSize))
                            .multilineTextAlignment(.center)
                            .environment(\.layoutDirection, .rightToLeft)
                            .frame(maxWidth: .infinity)
                    }
                    ForEach(quran.ayahs(of: surah.n)) { ayah in
                        Text(ayah.text + " ﴿\(arabicDigits(ayah.number))﴾")
                            .font(.custom("KFGQPCUthmanicScriptHAFS", size: settings.fontSize))
                            .multilineTextAlignment(.center)
                            .environment(\.layoutDirection, .rightToLeft)
                            .frame(maxWidth: .infinity)
                            .id(ayah.id)
                    }
                }
            }
            .scrollTargetLayout()
        }
        .scrollPosition($scroll)
        .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y } action: { _, y in if !autoOn { offsetY = y } }
        .onScrollTargetVisibilityChange(idType: String.self, threshold: 0.01) { ids in
            if let first = ids.first, let p = parse(first) { settings.position = p }
        }
        .foregroundStyle(dimmed ? Color.white.opacity(0.7) : Color.white)
        .background(Color.black)
        .focusable()
        .digitalCrownRotation($crown, from: -1000, through: 1000, sensitivity: .medium,
                              isContinuous: true, isHapticFeedbackEnabled: false)
        .onChange(of: crown) { old, new in
            guard autoOn else { return }
            settings.autoSpeed = min(max(settings.autoSpeed + (new - old) * 2, 4), 60)
        }
        .onTapGesture { autoOn.toggle() }
        .onLongPressGesture { showMenu = true }
        .task(id: autoOn) { await runAutoScroll() }
        .onAppear { scroll.scrollTo(id: quran.valid(settings.position).key, anchor: .top) }
        .sheet(isPresented: $showMenu) { WatchMenuView(quran: quran, settings: settings) { p in
            autoOn = false
            settings.position = p
            scroll.scrollTo(id: p.key, anchor: .top)
            showMenu = false
        } }
    }

    private func runAutoScroll() async {
        guard autoOn else { return }
        var last = ContinuousClock.now
        while !Task.isCancelled && autoOn {
            try? await Task.sleep(for: .milliseconds(100))
            let now = ContinuousClock.now
            let dt = last.duration(to: now)
            last = now
            // Time while the app was suspended must not make the text jump: advance by at most half a second.
            let seconds = min(Double(dt.components.seconds) + Double(dt.components.attoseconds) / 1e18, 0.5)
            offsetY += settings.autoSpeed * seconds
            scroll.scrollTo(y: offsetY)
        }
    }

    private func parse(_ id: String) -> WatchPosition? {
        let parts = id.split(separator: ":").compactMap { Int($0) }
        return parts.count == 2 ? WatchPosition(surah: parts[0], ayah: parts[1]) : nil
    }

    private func arabicDigits(_ n: Int) -> String {
        String(n).map { c in c.wholeNumberValue.map { String(UnicodeScalar(0x0660 + $0)!) } ?? String(c) }.joined()
    }
}

/// Long-press menu: jump to a surah, text size.
struct WatchMenuView: View {
    let quran: QuranText
    @Bindable var settings: ReaderSettings
    let jump: (WatchPosition) -> Void

    var body: some View {
        List {
            Section("حجم الخط") {
                Picker("حجم الخط", selection: $settings.sizeIndex) {
                    Text("صغير").tag(0); Text("وسط").tag(1); Text("كبير").tag(2)
                }
            }
            Section("السور") {
                ForEach(quran.surahs) { s in
                    Button("\(s.n). \(s.name)") { jump(WatchPosition(surah: s.n, ayah: 1)) }
                }
            }
        }
    }
}
