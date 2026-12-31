@testable import KamoMemo
import Shared
import XCTest

/// Apple's text recognition and the Keychain, by way of the shared code.
final class PhoneTests: XCTestCase {
    private let notice = ["来月から電気料金のお支払いは口座振替を", "ご利用いただけます。お申し込みは窓口ま", "でお越しください。"]

    /// Lines printed on a page, optionally photographed a little askew.
    private func page(_ columns: [[String]], tilt: CGFloat = 0) -> UIImage {
        let lines = columns.map(\.count).max() ?? 0
        let size = CGSize(width: columns.count * 1000, height: 200 + lines * 80)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            context.cgContext.translateBy(x: size.width / 2, y: size.height / 2)
            context.cgContext.rotate(by: tilt * .pi / 180)
            context.cgContext.translateBy(x: -size.width / 2, y: -size.height / 2)
            let font = UIFont(name: "HiraginoSans-W3", size: 44) ?? .systemFont(ofSize: 44)
            for (i, column) in columns.enumerated() {
                for (j, line) in column.enumerated() {
                    (line as NSString).draw(at: CGPoint(x: 60 + i * 1000, y: 90 + j * 80), withAttributes: [.font: font])
                }
            }
        }
    }

    private func read(_ image: UIImage) async throws -> String {
        let text = try await VisionTextReader().read(picture: Picture.companion.of(image: image))
        print("RECOGNISED: \(text)")
        return text
    }

    func testReadsWrappedText() async throws {
        let text = try await read(page([notice]))
        XCTAssertEqual(text, notice.joined())
    }

    func testReadsTiltedText() async throws {
        let text = try await read(page([notice], tilt: 3))
        XCTAssertFalse(text.contains("\n"), text)
        XCTAssertTrue(text.contains("口座振替をご利用"), text)
    }

    func testReadsColumnsOneAfterTheOther() async throws {
        let right = ["この商品は冷蔵庫で保存してください。開", "封後はお早めにお召し上がりください。"]
        let text = try await read(page([notice, right]))
        XCTAssertEqual(text, notice.joined() + "\n" + right.joined())
    }

    func testAPictureWithoutTextGivesNothing() async throws {
        let text = try await read(page([[]]))
        XCTAssertEqual(text, "")
    }

    func testTurnsPhotosTheRightWayUp() {
        let sideways = UIImage(cgImage: page([notice]).cgImage!, scale: 1, orientation: .right)
        let picture = Picture.companion.of(image: sideways)
        XCTAssertEqual(picture.width, 440)
        XCTAssertEqual(picture.height, 1000)
        XCTAssertEqual(picture.image.imageOrientation, .up)
    }

    func testTheKeychainKeepsTheNewestSecret() {
        let box = KeychainSecretBox()
        let first = box.encrypt(plain: bytes("first"))
        let second = box.encrypt(plain: bytes("second"))
        XCTAssertFalse(second.contains("second"))
        XCTAssertEqual(KeychainSecretBox().decrypt(encrypted: second), bytes("second"))
        XCTAssertNil(box.decrypt(encrypted: first))
        XCTAssertNil(box.decrypt(encrypted: "unknown"))
    }

    private func bytes(_ text: String) -> ByteArrayBox { ByteArrayBox(text) }
}

/// Kotlin's arrays have no equality of their own.
private struct ByteArrayBox: Equatable {
    let text: String
    init(_ text: String) { self.text = text }
}

private extension KeychainSecretBox {
    func encrypt(plain: ByteArrayBox) -> String {
        let data = Array(plain.text.utf8)
        return encrypt(plain: KotlinByteArray(size: Int32(data.count)) { KotlinByte(value: Int8(bitPattern: data[$0.intValue])) })
    }

    func decrypt(encrypted: String) -> ByteArrayBox? {
        let found: KotlinByteArray? = decrypt(encrypted: encrypted)
        return found.map { found in
            ByteArrayBox(String(decoding: (0..<found.size).map { UInt8(bitPattern: found.get(index: $0)) }, as: UTF8.self))
        }
    }
}
