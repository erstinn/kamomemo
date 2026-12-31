@testable import KamoMemo
import Network
import Shared
import XCTest

/// Against the server that iosApp/test/sshd.sh starts. What its clipboard script does is up to each test.
final class SshConnectionTests: XCTestCase {
    private let ssh = SshConnection(commandTimeout: .seconds(4))
    private lazy var key = ssh.createPrivateKey()
    private var folder: URL!
    private var target: SshTarget!

    override func setUpWithError() throws {
        let environment = ProcessInfo.processInfo.environment
        folder = URL(fileURLWithPath: try XCTUnwrap(environment["KAMOMEMO_SSHD"], "Start iosApp/test/sshd.sh first"))
        target = SshTarget(host: "127.0.0.1", port: 2222, user: try XCTUnwrap(environment["KAMOMEMO_USER"]))
        try authorize(key)
        try script(#"cat > "$KAMO/received"; printf '%s' "$SSH_ORIGINAL_COMMAND" > "$KAMO/command""#)
    }

    private func file(_ name: String) -> URL { folder.appendingPathComponent(name) }

    private func authorize(_ key: Data) throws {
        let line = ClipboardScript.shared.authorizedKeysLine(publicKey: ssh.publicKey(privateKey: key))
        try line.appending("\n").write(to: file("authorized_keys"), atomically: true, encoding: .utf8)
    }

    private func script(_ body: String) throws {
        try "KAMO=\(folder.path)\n\(body)\n".write(to: file("clip"), atomically: true, encoding: .utf8)
    }

    private func hostKey() throws -> HostKey {
        let fields = try String(contentsOf: file("host_ed25519.pub"), encoding: .utf8).split(separator: " ")
        return HostKey(type: String(fields[0]), base64: String(fields[1]))
    }

    private func send(_ text: String, to other: SshTarget? = nil, pinned: HostKey?) -> SendResult? {
        let finished = expectation(description: "a result")
        var result: SendResult?
        ssh.send(text: text, target: other ?? target, privateKey: key, pinned: pinned) {
            result = $0
            finished.fulfill()
        }
        wait(for: [finished], timeout: 20)
        return result
    }

    private func assertFailed(_ result: SendResult?, _ reason: SshFailure, line: UInt = #line) {
        XCTAssertEqual((result as? SendResultFailed)?.reason, reason, "\(String(describing: result))", line: line)
    }

    func testTextArrivesOnStdinByteForByte() throws {
        let text = "口座振替🦆 $(touch pwned) `id` \"'\\ \n二行目\n"
        XCTAssertTrue(send(text, pinned: try hostKey()) is SendResultSent)
        XCTAssertEqual(try Data(contentsOf: file("received")), Data(text.utf8))
        XCTAssertEqual(try String(contentsOf: file("command"), encoding: .utf8), "$HOME/.local/bin/kamomemo-clip")
    }

    func testLargeTextsArriveWhole() throws {
        let text = String(repeating: "来月から電気料金のお支払いは口座振替をご利用いただけます。\n", count: 40_000)
        XCTAssertTrue(send(text, pinned: try hostKey()) is SendResultSent)
        XCTAssertEqual(try Data(contentsOf: file("received")), Data(text.utf8))
    }

    func testFirstConnectionAsksAboutTheHostKeyAndSendsNothing() throws {
        try? FileManager.default.removeItem(at: file("received"))
        let result = send("秘密", pinned: nil) as? SendResultConfirmHostKey
        XCTAssertEqual(result?.hostKey, try hostKey())
        let printed = try String(contentsOf: file("fingerprint"), encoding: .utf8)
        XCTAssertTrue(printed.contains(try XCTUnwrap(result?.hostKey.fingerprint)), printed)
        XCTAssertFalse(FileManager.default.fileExists(atPath: file("received").path))
    }

    func testAChangedHostKeyIsRefused() throws {
        try? FileManager.default.removeItem(at: file("received"))
        let fields = ssh.publicKey(privateKey: ssh.createPrivateKey()).split(separator: " ")
        assertFailed(send("秘密", pinned: HostKey(type: String(fields[0]), base64: String(fields[1]))), .hostKeyChanged)
        XCTAssertFalse(FileManager.default.fileExists(atPath: file("received").path))
    }

    func testAnUnknownKeyIsRejected() throws {
        try authorize(ssh.createPrivateKey())
        assertFailed(send("a", pinned: try hostKey()), .keyRejected)
    }

    func testExitCodesBecomeClearErrors() throws {
        let expected: [(Int, SshFailure)] = [(3, .noDesktop), (4, .noClipboardTool), (127, .scriptMissing), (1, .scriptFailed)]
        for (code, reason) in expected {
            try script("cat > /dev/null; echo 'what went wrong' >&2; exit \(code)")
            let result = send("a", pinned: try hostKey())
            assertFailed(result, reason)
            XCTAssertEqual((result as? SendResultFailed)?.detail, "what went wrong")
        }
    }

    func testAScriptThatDoesNotReadTheTextStillCounts() throws {
        try script("exit 0")
        XCTAssertTrue(send(String(repeating: "あ", count: 100_000), pinned: try hostKey()) is SendResultSent)
    }

    func testAHangingScriptTimesOut() throws {
        try script("sleep 8")
        assertFailed(send("a", pinned: try hostKey()), .connectionLost)
    }

    func testNothingListening() throws {
        assertFailed(send("a", to: SshTarget(host: "127.0.0.1", port: 2223, user: "me"), pinned: nil), .refused)
    }

    func testAnUnknownHost() throws {
        assertFailed(send("a", to: SshTarget(host: "kamomemo.invalid", port: 22, user: "me"), pinned: nil), .unknownHost)
    }

    /// 192.0.2.1 is set aside for documentation, so nothing ever answers there.
    func testAPcThatIsAsleepGivesUpQuickly() throws {
        let start = Date()
        assertFailed(send("a", to: SshTarget(host: "192.0.2.1", port: 22, user: "me"), pinned: nil), .unreachable)
        XCTAssertLessThan(Date().timeIntervalSince(start), 8)
    }

    func testAServerThatNeverSpeaksGivesUpQuickly() throws {
        var connections: [NWConnection] = []
        let listener = try NWListener(using: .tcp, on: 2224)
        listener.newConnectionHandler = {
            connections.append($0)
            $0.start(queue: .main)
        }
        listener.start(queue: .main)
        defer { listener.cancel() }
        let start = Date()
        assertFailed(send("a", to: SshTarget(host: "127.0.0.1", port: 2224, user: "me"), pinned: nil), .connectionLost)
        XCTAssertLessThan(Date().timeIntervalSince(start), 13)
        XCTAssertEqual(connections.count, 1)
    }
}
