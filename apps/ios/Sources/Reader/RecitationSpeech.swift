import AVFoundation
import Observation
import Speech

@MainActor @Observable
final class RecitationSpeech {
    enum Phase { case idle, requesting, listening, finishing }
    private(set) var phase: Phase = .idle
    var transcript = ""
    var checked = false
    var message: String?
    private var sessionID = UUID()
    private var engine: AVAudioEngine?
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var recognition: SFSpeechRecognitionTask?
    private var timeout: Task<Void, Never>?

    func start() async {
        guard phase == .idle else { return }
        phase = .requesting
        message = nil
        let id = UUID()
        sessionID = id
        let status = await withCheckedContinuation { continuation in
            SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0) }
        }
        guard sessionID == id else { return }
        guard status == .authorized, await AVAudioApplication.requestRecordPermission() else {
            if sessionID == id { cancel("فعّل إذن الميكروفون والتعرّف على الكلام في الإعدادات أو اكتب ما قرأت.") }
            return
        }
        guard sessionID == id else { return }
        guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "ar-SA")),
              recognizer.isAvailable else {
            cancel("التعرّف على الكلام بالعربية غير متاح الآن. اكتب ما قرأت.")
            return
        }
        let audio = AVAudioSession.sharedInstance()
        do {
            try audio.setCategory(.record, mode: .measurement)
            try audio.setActive(true)
            let engine = AVAudioEngine()
            let input = engine.inputNode
            let format = input.outputFormat(forBus: 0)
            guard format.sampleRate > 0, format.channelCount > 0 else {
                try? audio.setActive(false, options: .notifyOthersOnDeactivation)
                cancel("لا يوجد ميكروفون متاح.")
                return
            }
            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = false
            request.requiresOnDeviceRecognition = recognizer.supportsOnDeviceRecognition
            self.request = request
            self.engine = engine
            Self.installTap(input, format: format, request: request)
            recognition = recognizer.recognitionTask(with: request) { @Sendable [weak self] result, error in
                guard error != nil || result?.isFinal == true else { return }
                let text = result?.isFinal == true ? result?.bestTranscription.formattedString : nil
                Task { @MainActor in
                    guard let self, self.sessionID == id else { return }
                    self.cancel()
                    guard let text, !text.isEmpty else {
                        self.message = "لم يُستلم نص. أعد التسميع أو اكتب ما قرأت."
                        return
                    }
                    self.transcript = [self.transcript, text].filter { !$0.isEmpty }.joined(separator: " ")
                    self.checked = true
                }
            }
            try engine.start()
            phase = .listening
            timeout = Task { [weak self] in
                try? await Task.sleep(for: .seconds(55))
                guard !Task.isCancelled else { return }
                self?.finish()
            }
        } catch {
            cancel("تعذّر بدء التسجيل. تحقّق من الميكروفون وأعد المحاولة.")
        }
    }

    // AVAudioEngine invokes the tap on its audio thread, outside the main actor.
    private nonisolated static func installTap(_ input: AVAudioInputNode, format: AVAudioFormat,
                                               request: SFSpeechAudioBufferRecognitionRequest) {
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in
            request.append(buffer)
        }
    }

    func finish() {
        guard phase == .listening else { return }
        phase = .finishing
        stopAudio()
        timeout?.cancel()
        timeout = Task { [weak self] in
            try? await Task.sleep(for: .seconds(10))
            guard !Task.isCancelled else { return }
            self?.cancel("تعذّر التعرّف على الكلام. أعد المحاولة.")
        }
    }

    func cancel(_ error: String? = nil) {
        sessionID = UUID()
        timeout?.cancel()
        timeout = nil
        stopAudio()
        recognition?.cancel()
        recognition = nil
        phase = .idle
        message = error
    }

    private func stopAudio() {
        guard let engine else { return }
        engine.stop()
        engine.inputNode.removeTap(onBus: 0)
        request?.endAudio()
        request = nil
        self.engine = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}
