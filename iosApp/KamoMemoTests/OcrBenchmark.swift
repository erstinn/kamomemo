@testable import KamoMemo
import Shared
import Vision
import XCTest

/// Reads the pictures in benchmark/ the way the app does and writes what it found next to them, for
/// tools/benchmark/score.py. Only runs when KAMOMEMO_BENCHMARK says where the pictures are.
final class OcrBenchmark: XCTestCase {
    private struct Page: Decodable { let file: String }

    private func forEachPicture(_ name: String, _ work: (Data) async throws -> [String: Any]) async throws {
        guard let folder = ProcessInfo.processInfo.environment["KAMOMEMO_BENCHMARK"] else { throw XCTSkip("Not asked for") }
        for set in ["unseen", "layouts", "test", "real", "photos"] {
            let pictures = URL(fileURLWithPath: folder).appendingPathComponent(set)
            guard let truth = try? Data(contentsOf: pictures.appendingPathComponent("truth.json")) else { continue }
            var results: [[String: Any]] = []
            for page in try JSONDecoder().decode([Page].self, from: truth) {
                var result = try await work(Data(contentsOf: pictures.appendingPathComponent(page.file)))
                result["file"] = page.file
                results.append(result)
            }
            let output = URL(fileURLWithPath: folder).appendingPathComponent("\(name)-\(set).json")
            try JSONSerialization.data(withJSONObject: results).write(to: output)
        }
    }

    func testReadsEveryPicture() async throws {
        let reader = SwiftNetworksKt.JapaneseTextReader(swift: OnnxNetworks())
        let data = try XCTUnwrap(Bundle.main.url(forResource: "ios-data", withExtension: nil))
        let vocabulary = IosStorageKt.Vocabulary(folder: data)
        // The app does this while it starts.
        try await reader.warmUp()
        try await vocabulary.warmUp()
        try await forEachPicture("ios") { data in
            let memory = PeakMemory()
            let start = Date()
            let picture = try XCTUnwrap(Picture.companion.of(data: data))
            let page = try await reader.read(picture: picture, orientation: .auto_) { _ in }
            let text = try await vocabulary.correct(page: page).text
            let millis = Int(Date().timeIntervalSince(start) * 1000)
            return ["text": text, "read": page.text, "millis": millis, "peakMb": memory.stop()]
        }
    }

    /// What Apple's text recognition reads, which the app used before. Its own language correction
    /// makes no difference to speak of.
    func testRecordsWhatVisionSees() async throws {
        for corrected in [false, true] {
            try await forEachPicture(corrected ? "vision-corrected" : "vision") { data in
                let request = VNRecognizeTextRequest()
                request.recognitionLevel = .accurate
                request.recognitionLanguages = ["ja-JP", "en-US"]
                request.usesLanguageCorrection = corrected
                let memory = PeakMemory()
                let start = Date()
                try VNImageRequestHandler(data: data).perform([request])
                let millis = Int(Date().timeIntervalSince(start) * 1000)
                let lines = (request.results ?? []).map { found -> [String: Any] in
                    let guesses = found.topCandidates(5)
                    return [
                        "text": guesses.first?.string ?? "",
                        "confidence": guesses.first?.confidence ?? 0,
                        "candidates": guesses.map { [$0.string, $0.confidence] as [Any] },
                        "corners": [found.topLeft, found.topRight, found.bottomRight, found.bottomLeft].flatMap { [$0.x, 1 - $0.y] },
                    ]
                }
                return ["text": lines.compactMap { $0["text"] as? String }.joined(separator: "\n"), "millis": millis, "peakMb": memory.stop(), "lines": lines]
            }
        }
    }

    /// The document reader that came with iOS 26. The app also has to run on iOS 16.
    func testRecordsWhatTheDocumentReaderSees() async throws {
        guard #available(iOS 26.0, *) else { throw XCTSkip("Needs iOS 26") }
        try await forEachPicture("vision-documents") { data in
            var request = RecognizeDocumentsRequest()
            request.textRecognitionOptions.recognitionLanguages = [Locale.Language(identifier: "ja-JP")]
            let start = Date()
            let found = try await request.perform(on: data)
            return [
                "text": found.map { $0.document.text.transcript }.joined(separator: "\n"),
                "millis": Int(Date().timeIntervalSince(start) * 1000),
            ]
        }
    }

    /// The most memory the app held, looked up fifty times a second.
    private final class PeakMemory {
        private let lock = NSLock()
        private var peak: UInt64 = 0
        private var running = true

        init() {
            Thread.detachNewThread { [self] in
                while true {
                    lock.lock()
                    peak = max(peak, Self.footprint())
                    let goOn = running
                    lock.unlock()
                    if !goOn { return }
                    Thread.sleep(forTimeInterval: 0.02)
                }
            }
        }

        func stop() -> Int {
            lock.lock()
            defer { lock.unlock() }
            running = false
            return Int(max(peak, Self.footprint()) / 1_048_576)
        }

        private static func footprint() -> UInt64 {
            var info = task_vm_info_data_t()
            var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
            let status = withUnsafeMutablePointer(to: &info) { pointer in
                pointer.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                    task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
                }
            }
            return status == KERN_SUCCESS ? info.phys_footprint : 0
        }
    }
}
