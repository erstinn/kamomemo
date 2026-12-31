@testable import KamoMemo
import Shared
import XCTest

/// Reading pictures on a phone and the Keychain, by way of the shared code.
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

    private static let reader = SwiftNetworksKt.JapaneseTextReader(swift: OnnxNetworks())

    private func read(_ image: UIImage, _ orientation: Orientation = .auto_) async throws -> String {
        let text = try await Self.reader.read(picture: Picture.companion.of(image: image), orientation: orientation) { _ in }.text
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
        XCTAssertEqual(picture.pixels.width, 440)
        XCTAssertEqual(picture.pixels.height, 1000)
    }

    func testReadsAPhotoThatLiesOnItsSide() async throws {
        // The camera turns the picture to the left and notes that it has to be turned back.
        let upright = page([notice])
        let size = CGSize(width: upright.size.height, height: upright.size.width)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let stored = UIGraphicsImageRenderer(size: size, format: format).image { context in
            context.cgContext.translateBy(x: 0, y: size.height)
            context.cgContext.rotate(by: -.pi / 2)
            upright.draw(at: .zero)
        }
        let text = try await read(UIImage(cgImage: stored.cgImage!, scale: 1, orientation: .right))
        XCTAssertEqual(text, notice.joined())
    }

    /// Columns of characters, the first one on the right.
    private func vertical(_ columns: [String]) -> UIImage {
        let size = CGSize(width: 200 + columns.count * 80, height: 1000)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            let font = UIFont(name: "HiraMinProN-W3", size: 44) ?? .systemFont(ofSize: 44)
            for (i, column) in columns.enumerated() {
                for (j, character) in column.enumerated() {
                    let place = CGPoint(x: size.width - 144 - CGFloat(i * 80), y: 90 + CGFloat(j * 46))
                    (String(character) as NSString).draw(at: place, withAttributes: [.font: font])
                }
            }
        }
    }

    func testReadsColumnsFromRightToLeft() async throws {
        let columns = ["吾輩は猫である名前はまだ無いどこ", "で生れたかとんと見当がつかぬ何で", "も薄暗いじめじめした所で"]
        let text = try await read(vertical(columns))
        XCTAssertEqual(text, columns.joined())
    }

    func testTheKeychainKeepsTheNewestSecret() {
        let box = KeychainSecretBox()
        let first = box.encrypt(plain: bytes("first"))
        let second = box.encrypt(plain: bytes("second"))
        XCTAssertFalse(second.contains("second"))
        XCTAssertEqual(text(KeychainSecretBox().decrypt(encrypted: second)), "second")
        XCTAssertNil(box.decrypt(encrypted: first))
        XCTAssertNil(box.decrypt(encrypted: "unknown"))
    }

    private func bytes(_ text: String) -> KotlinByteArray {
        let data = Array(text.utf8)
        return KotlinByteArray(size: Int32(data.count)) { KotlinByte(value: Int8(bitPattern: data[$0.intValue])) }
    }

    private func text(_ bytes: KotlinByteArray?) -> String? {
        bytes.map { bytes in
            String(decoding: (0..<bytes.size).map { UInt8(bitPattern: bytes.get(index: $0)) }, as: UTF8.self)
        }
    }
}
