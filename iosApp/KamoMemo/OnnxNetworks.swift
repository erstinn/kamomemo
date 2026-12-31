import Foundation
import Shared

/// Runs the networks that read pictures, for the shared code.
final class OnnxNetworks: SwiftNetworks {
    func load(path: String, threads: Int32) -> SwiftNetwork? {
        report { try OnnxNetwork(path, threads) }
    }
}

/// The functions of ONNX Runtime. It speaks C: each of them returns nil, or else what went wrong.
private let ort: OrtApi = OrtGetApiBase().pointee.GetApi(UInt32(ORT_API_VERSION))!.pointee

private struct OnnxError: Error {
    let message: String
}

private func check(_ status: OpaquePointer?) throws {
    guard let status else { return }
    defer { ort.ReleaseStatus(status) }
    throw OnnxError(message: String(cString: ort.GetErrorMessage(status)!))
}

private func report<Result>(_ work: () throws -> Result) -> Result? {
    do {
        return try work()
    } catch {
        NSLog("KamoMemo: a network failed: \(error)")
        return nil
    }
}

/// The app keeps its networks until it ends, so what is made here is never released.
private final class OnnxNetwork: SwiftNetwork {
    private var session: OpaquePointer?
    private var memory: OpaquePointer?
    private var inputs: [UnsafePointer<CChar>?] = []
    private var outputs: [UnsafePointer<CChar>?] = []

    init(_ path: String, _ threads: Int32) throws {
        // There is only one environment. Asking a second time returns the same.
        var environment: OpaquePointer?
        try check(ort.CreateEnv(ORT_LOGGING_LEVEL_WARNING, "KamoMemo", &environment))
        var options: OpaquePointer?
        try check(ort.CreateSessionOptions(&options))
        defer { ort.ReleaseSessionOptions(options) }
        try check(ort.SetIntraOpNumThreads(options, threads))
        // Without this, idle threads spin while they wait for work, which only warms the phone.
        try check(ort.AddSessionConfigEntry(options, "session.intra_op.allow_spinning", "0"))
        // Otherwise it keeps all the memory it ever needed, and that once for every size of picture.
        try check(ort.DisableMemPattern(options))
        try check(ort.DisableCpuMemArena(options))
        try check(ort.CreateSession(environment, path, options, &session))
        try check(ort.CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &memory))

        var allocator: UnsafeMutablePointer<OrtAllocator>?
        try check(ort.GetAllocatorWithDefaultOptions(&allocator))
        var name: UnsafeMutablePointer<CChar>?
        try check(ort.SessionGetInputName(session, 0, allocator, &name))
        inputs = [UnsafePointer(name)]
        var count = 0
        try check(ort.SessionGetOutputCount(session, &count))
        for index in 0..<count {
            try check(ort.SessionGetOutputName(session, index, allocator, &name))
            outputs.append(UnsafePointer(name))
        }
    }

    func compute(input: Data, shape: [KotlinLong]) -> [Data]? {
        report {
            try input.withUnsafeBytes { bytes in
                let size = shape.map { $0.int64Value }
                // It only reads the numbers, although it does not say so.
                let start = UnsafeMutableRawPointer(mutating: bytes.baseAddress)
                var tensor: OpaquePointer?
                try check(ort.CreateTensorWithDataAsOrtValue(memory, start, bytes.count, size, size.count, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &tensor))
                defer { ort.ReleaseValue(tensor) }
                var results = [OpaquePointer?](repeating: nil, count: outputs.count)
                defer { results.forEach { ort.ReleaseValue($0) } }
                try check(ort.Run(session, nil, inputs, [tensor], 1, outputs, outputs.count, &results))
                return try results.map { try numbers(in: $0) }
            }
        }
    }

    private func numbers(in value: OpaquePointer?) throws -> Data {
        var info: OpaquePointer?
        try check(ort.GetTensorTypeAndShape(value, &info))
        defer { ort.ReleaseTensorTypeAndShapeInfo(info) }
        var count = 0
        try check(ort.GetTensorShapeElementCount(info, &count))
        var start: UnsafeMutableRawPointer?
        try check(ort.GetTensorMutableData(value, &start))
        return start.map { Data(bytes: $0, count: count * MemoryLayout<Float>.size) } ?? Data()
    }
}
