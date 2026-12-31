import Foundation
import OnnxRuntimeBindings
import Shared

/// Runs the networks that read pictures, for the shared code.
final class OnnxNetworks: SwiftNetworks {
    private let environment = try? ORTEnv(loggingLevel: .warning)

    func load(path: String, threads: Int32) -> SwiftNetwork? {
        guard let environment else { return nil }
        return try? OnnxNetwork(environment, path, threads)
    }
}

private final class OnnxNetwork: SwiftNetwork {
    private let session: ORTSession
    private let input: String
    private let outputs: [String]

    init(_ environment: ORTEnv, _ path: String, _ threads: Int32) throws {
        let options = try ORTSessionOptions()
        try options.setIntraOpNumThreads(threads)
        // Without this, idle threads spin while they wait for work, which only warms the phone.
        try options.addConfigEntry(withKey: "session.intra_op.allow_spinning", value: "0")
        session = try ORTSession(env: environment, modelPath: path, sessionOptions: options)
        input = try session.inputNames()[0]
        outputs = try session.outputNames()
    }

    func run(input data: Data, shape: [KotlinLong]) -> [Data]? {
        do {
            let value = try ORTValue(tensorData: NSMutableData(data: data), elementType: .float, shape: shape.map { NSNumber(value: $0.int64Value) })
            let results = try session.run(withInputs: [input: value], outputNames: Set(outputs), runOptions: nil)
            return try outputs.map { name in
                guard let result = results[name] else { throw CocoaError(.coderValueNotFound) }
                return try result.tensorData() as Data
            }
        } catch {
            NSLog("KamoMemo: a network failed: \(error)")
            return nil
        }
    }
}
