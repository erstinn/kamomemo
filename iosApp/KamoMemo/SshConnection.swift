import CryptoKit
import Foundation
import Network
import NIOCore
import NIOSSH
import NIOTransportServices
import Shared

/// Sends text to the PC's clipboard: ssh user@host kamomemo-clip, with the text on stdin.
///
/// Only the key logs in, there are no passwords. Without a pinned host key it only fetches the
/// server's key, and with one it refuses any other before the login.
final class SshConnection: NSObject, SwiftSsh {
    private let connectTimeout: TimeAmount
    private let commandTimeout: TimeAmount
    private let group = NIOTSEventLoopGroup(loopCount: 1)

    init(connectTimeout: TimeAmount = .seconds(5), commandTimeout: TimeAmount = .seconds(12)) {
        self.connectTimeout = connectTimeout
        self.commandTimeout = commandTimeout
    }

    func createPrivateKey() -> Data {
        Curve25519.Signing.PrivateKey().rawRepresentation
    }

    func publicKey(privateKey: Data) -> String {
        guard let key = try? Curve25519.Signing.PrivateKey(rawRepresentation: privateKey) else { return "" }
        return String(openSSHPublicKey: NIOSSHPrivateKey(ed25519Key: key).publicKey)
    }

    func send(text: String, target: SshTarget, privateKey: Data, pinned: HostKey?, done: @escaping (SendResult) -> Void) {
        guard let key = try? Curve25519.Signing.PrivateKey(rawRepresentation: privateKey) else {
            done(SendResultFailed(reason: .keyRejected, detail: nil))
            return
        }
        let loop = group.next()
        let attempt = Attempt(loop: loop, done: done)
        let bootstrap = NIOTSConnectionBootstrap(group: loop)
            // The attempt has a time limit of its own.
            .connectTimeout(.minutes(5))
            .channelInitializer { channel in
                attempt.connection = channel
                return channel.eventLoop.makeCompletedFuture {
                    let configuration = SSHClientConfiguration(
                        userAuthDelegate: KeyLogin(user: target.user, key: NIOSSHPrivateKey(ed25519Key: key), attempt: attempt),
                        serverAuthDelegate: PinnedHostKey(pinned: pinned, attempt: attempt)
                    )
                    let ssh = NIOSSHHandler(role: .client(configuration), allocator: channel.allocator, inboundChildChannelInitializer: nil)
                    let sync = channel.pipeline.syncOperations
                    try sync.addHandler(ConnectingHandler(timeout: self.connectTimeout, attempt: attempt))
                    try sync.addHandler(ssh)
                    try sync.addHandler(ClosingHandler(attempt: attempt))
                    self.openCommand(on: ssh, loop: loop, text: text, attempt: attempt)
                }
            }
        loop.execute {
            attempt.limit(self.connectTimeout)
            bootstrap.connect(host: target.host, port: Int(target.port)).whenFailure { attempt.fail($0) }
        }
    }

    /// The command starts as soon as the login has worked.
    private func openCommand(on ssh: NIOSSHHandler, loop: EventLoop, text: String, attempt: Attempt) {
        let opened = loop.makePromise(of: Channel.self)
        opened.futureResult.whenFailure { attempt.fail($0) }
        ssh.createChannel(opened) { channel, _ in
            channel.eventLoop.makeCompletedFuture {
                let command = CommandHandler(text: text, timeout: self.commandTimeout, attempt: attempt)
                try channel.pipeline.syncOperations.addHandler(command)
            }
        }
    }
}

/// One try to send something. Whatever happens first decides the result. Only used on its event loop.
private final class Attempt {
    var connection: Channel?
    private let loop: EventLoop
    private var done: ((SendResult) -> Void)?
    private var timer: Scheduled<Void>?
    private var extended = false
    private var connected: Bool { connection?.isActive ?? false }

    init(loop: EventLoop, done: @escaping (SendResult) -> Void) {
        self.loop = loop
        self.done = done
    }

    func finish(_ result: SendResult) {
        guard let done else { return }
        self.done = nil
        timer?.cancel()
        connection?.close(promise: nil)
        done(result)
    }

    func fail(_ reason: SshFailure, _ detail: String? = nil) {
        finish(SendResultFailed(reason: reason, detail: detail))
    }

    func fail(_ error: Error) {
        switch error as? NWError {
        case .dns: fail(.unknownHost)
        case .posix(.ECONNREFUSED): fail(.refused)
        default: fail(connected ? .connectionLost : .unreachable, "\(error)")
        }
    }

    /// Starts the clock anew.
    func limit(_ time: TimeAmount) {
        timer?.cancel()
        timer = loop.scheduleTask(in: time) { self.timeIsUp() }
    }

    private func timeIsUp() {
        guard let connection, !connected else {
            fail(connected ? .connectionLost : .unreachable, "No answer in time")
            return
        }
        connection.getOption(NIOTSChannelOptions.currentPath).whenComplete { path in
            guard case .success(let path) = path, path.unsatisfiedReason == .localNetworkDenied else {
                self.fail(.unreachable)
                return
            }
            // iOS may be asking the user right now. The connection goes on by itself after a yes.
            if self.extended { self.fail(.localNetworkDenied) } else {
                self.extended = true
                self.limit(.seconds(20))
            }
        }
    }
}

/// Hears why a connection is not there yet. iOS would go on trying.
private final class ConnectingHandler: ChannelInboundHandler {
    typealias InboundIn = Any
    private let timeout: TimeAmount
    private let attempt: Attempt

    init(timeout: TimeAmount, attempt: Attempt) {
        self.timeout = timeout
        self.attempt = attempt
    }

    func channelActive(context: ChannelHandlerContext) {
        // The server is there. Now it has as long again for the login.
        attempt.limit(timeout)
        context.fireChannelActive()
    }

    func userInboundEventTriggered(context: ChannelHandlerContext, event: Any) {
        if let waiting = event as? NIOTSNetworkEvents.WaitingForConnectivity {
            switch waiting.transientError {
            case .dns, .posix(.ECONNREFUSED): attempt.fail(waiting.transientError)
            default: break
            }
        }
        context.fireUserInboundEventTriggered(event)
    }
}

/// Knows one key at most, and never learns another by itself.
private final class PinnedHostKey: NIOSSHClientServerAuthenticationDelegate {
    private struct Refused: Error {}
    private let pinned: HostKey?
    private let attempt: Attempt

    init(pinned: HostKey?, attempt: Attempt) {
        self.pinned = pinned
        self.attempt = attempt
    }

    func validateHostKey(hostKey: NIOSSHPublicKey, validationCompletePromise: EventLoopPromise<Void>) {
        let fields = String(openSSHPublicKey: hostKey).split(separator: " ").map(String.init)
        let offered = HostKey(type: fields[0], base64: fields[1])
        if let pinned, offered.isEqual(pinned) {
            validationCompletePromise.succeed(())
            return
        }
        if pinned == nil {
            attempt.finish(SendResultConfirmHostKey(hostKey: offered))
        } else {
            attempt.fail(.hostKeyChanged, offered.fingerprint)
        }
        validationCompletePromise.fail(Refused())
    }
}

/// Offers the key once.
private final class KeyLogin: NIOSSHClientUserAuthenticationDelegate {
    private let user: String
    private let key: NIOSSHPrivateKey
    private let attempt: Attempt
    private var offered = false

    init(user: String, key: NIOSSHPrivateKey, attempt: Attempt) {
        self.user = user
        self.key = key
        self.attempt = attempt
    }

    func nextAuthenticationType(
        availableMethods: NIOSSHAvailableUserAuthenticationMethods,
        nextChallengePromise: EventLoopPromise<NIOSSHUserAuthenticationOffer?>
    ) {
        guard !offered, availableMethods.contains(.publicKey) else {
            attempt.fail(.keyRejected)
            nextChallengePromise.succeed(nil)
            return
        }
        offered = true
        nextChallengePromise.succeed(
            NIOSSHUserAuthenticationOffer(username: user, serviceName: "", offer: .privateKey(.init(privateKey: key)))
        )
    }
}

/// Runs the clipboard script, hands it the text and waits for it to end.
private final class CommandHandler: ChannelInboundHandler {
    typealias InboundIn = SSHChannelData
    typealias OutboundOut = SSHChannelData
    private let text: String
    private let timeout: TimeAmount
    private let attempt: Attempt
    private var errors = ByteBuffer()
    private var exitStatus: Int?

    init(text: String, timeout: TimeAmount, attempt: Attempt) {
        self.text = text
        self.timeout = timeout
        self.attempt = attempt
    }

    func handlerAdded(context: ChannelHandlerContext) {
        // The end of the script's output comes before its exit status.
        context.channel.setOption(ChannelOptions.allowRemoteHalfClosure, value: true).whenFailure { self.attempt.fail($0) }
    }

    func channelActive(context: ChannelHandlerContext) {
        attempt.limit(timeout)
        let command = SSHChannelRequestEvent.ExecRequest(command: ClipboardScript.shared.COMMAND, wantReply: false)
        context.triggerUserOutboundEvent(command, promise: nil)
        let input = SSHChannelData(type: .channel, data: .byteBuffer(context.channel.allocator.buffer(string: text)))
        context.writeAndFlush(wrapOutboundOut(input), promise: nil)
        context.close(mode: .output, promise: nil)
        context.fireChannelActive()
    }

    func channelRead(context: ChannelHandlerContext, data: NIOAny) {
        let data = unwrapInboundIn(data)
        guard data.type == .stdErr, case .byteBuffer(var bytes) = data.data, errors.readableBytes < 10_000 else { return }
        errors.writeBuffer(&bytes)
    }

    func userInboundEventTriggered(context: ChannelHandlerContext, event: Any) {
        if let status = event as? SSHChannelRequestEvent.ExitStatus { exitStatus = status.exitStatus }
        context.fireUserInboundEventTriggered(event)
    }

    func channelInactive(context: ChannelHandlerContext) {
        let status = exitStatus.map { KotlinInt(value: Int32($0)) }
        attempt.finish(ClipboardScript.shared.result(exitStatus: status, errors: String(buffer: errors)))
        context.fireChannelInactive()
    }

    func errorCaught(context: ChannelHandlerContext, error: Error) {
        attempt.fail(error)
    }
}

/// The last to hear of the connection's end.
private final class ClosingHandler: ChannelInboundHandler {
    typealias InboundIn = Any
    private let attempt: Attempt

    init(attempt: Attempt) { self.attempt = attempt }

    func channelInactive(context: ChannelHandlerContext) {
        attempt.fail(.connectionLost)
        context.fireChannelInactive()
    }

    func errorCaught(context: ChannelHandlerContext, error: Error) {
        attempt.fail(.connectionLost, "\(error)")
    }
}
