import MushafCore
import SwiftUI

struct RecitationSheet: View {
    let library: MushafLibrary
    let page: Int
    @State private var index = 0
    @State private var speech = RecitationSpeech()
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase

    private var verses: [AyahKey] {
        var seen = Set<AyahKey>()
        return (library.page(page)?.lines ?? []).flatMap(\.words)
            .filter { $0.charType == .word && seen.insert($0.ayahKey).inserted }
            .map(\.ayahKey)
    }

    var body: some View {
        let keys = verses
        NavigationStack {
            VStack {
                if keys.indices.contains(index) {
                    let ayah = keys[index]
                    HStack {
                        Button("السابقة") { move(-1) }.disabled(index == 0)
                        Spacer()
                        Text("\(library.surahNames[ayah.surah] ?? "") · الآية \(ArabicDigits.string(ayah.ayah))")
                            .font(.headline)
                        Spacer()
                        Button("التالية") { move(1) }.disabled(index + 1 == keys.count)
                    }
                    .disabled(speech.phase != .idle)
                    .padding(.horizontal)
                    if let text = try? library.database.ayahText(ayah), !text.isEmpty {
                        attempt(text).id(ayah)
                    } else {
                        Text("تعذّر تحميل نص الآية.")
                    }
                } else {
                    Text("تعذّر تحميل آيات الصفحة.")
                }
            }
            .navigationTitle("التسميع")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("إغلاق") { dismiss() }
                }
            }
        }
        .environment(\.layoutDirection, .rightToLeft)
        .onDisappear { speech.cancel() }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background || (phase == .inactive && speech.phase == .listening) {
                speech.cancel()
            }
        }
    }

    private func move(_ delta: Int) {
        speech.cancel()
        speech = RecitationSpeech()
        index += delta
    }

    private func attempt(_ reference: String) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text("اقرأ الآية كاملة من الذاكرة. تُقارن الكلمات بمصحف حفص فقط، دون تقييم التجويد أو الحركات.")
                capture
                Text("قد تعالج خدمة التعرّف على الصوت تسجيلك عبر الإنترنت وقد تخطئ في نقل الكلمات.")
                    .font(.footnote).foregroundStyle(.secondary)
                if let message = speech.message { Text(message).foregroundStyle(.red) }
                TextField("ما قرأت · قابل للتعديل", text: Binding(
                    get: { speech.transcript },
                    set: { speech.transcript = $0; speech.checked = false; speech.message = nil }
                ), axis: .vertical)
                .lineLimit(2...5)
                .textFieldStyle(.roundedBorder)
                .disabled(speech.phase != .idle)
                .accessibilityIdentifier("recitation-transcript")
                HStack {
                    Button("راجع الكلمات") { speech.checked = true }
                        .buttonStyle(.bordered)
                        .disabled(speech.transcript.isEmpty)
                    Button("محاولة جديدة") { speech = RecitationSpeech() }
                }
                .disabled(speech.phase != .idle)
                if speech.checked {
                    feedback(reference)
                }
            }
            .padding()
        }
        .scrollDismissesKeyboard(.interactively)
    }

    private var capture: some View {
        Button {
            if speech.phase == .listening { speech.finish() }
            else { Task { await speech.start() } }
        } label: {
            Group {
                switch speech.phase {
                case .idle:
                    Label(speech.transcript.isEmpty ? "ابدأ التسميع" : "أكمل التسميع", systemImage: "mic.fill")
                case .listening: Label("إيقاف ومراجعة", systemImage: "stop.fill")
                case .requesting: ProgressView("جارٍ تجهيز الميكروفون")
                case .finishing: ProgressView("جارٍ التعرّف على الكلمات")
                }
            }
            .frame(maxWidth: .infinity, minHeight: 38)
        }
        .buttonStyle(.borderedProminent)
        .disabled(speech.phase == .requesting || speech.phase == .finishing)
        .accessibilityIdentifier("recite")
    }

    @ViewBuilder private func feedback(_ reference: String) -> some View {
        if let differences = Recitation.compare(reference, speech.transcript) {
            if differences.isEmpty {
                Label("تطابقت الكلمات", systemImage: "checkmark.circle.fill").foregroundStyle(.green)
            } else {
                Text("مواضع للمراجعة · \(ArabicDigits.string(differences.count))").font(.headline)
                ForEach(differences.indices, id: \.self) { i in
                    Divider()
                    let item = differences[i]
                    let number = ArabicDigits.string(item.position)
                    if let expected = item.expected {
                        if let heard = item.heard {
                            Text("الكلمة \(number) · في المصحف «\(expected)» وظهر في النص «\(heard)»")
                        } else {
                            Text("الكلمة \(number) · لم تظهر «\(expected)»")
                        }
                    } else if let heard = item.heard {
                        if item.position == 1 {
                            Text("في البداية · كلمة زائدة «\(heard)»")
                        } else {
                            Text("بعد الكلمة \(ArabicDigits.string(item.position - 1)) · كلمة زائدة «\(heard)»")
                        }
                    }
                }
            }
            Text("نص المصحف").font(.headline)
            Text(verbatim: reference).font(.title2).lineSpacing(10)
        } else {
            Text("تحقّق من النص وأعد المحاولة بآية واحدة.")
        }
    }
}
