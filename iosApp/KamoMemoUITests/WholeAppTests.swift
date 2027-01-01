import XCTest

/// Uses the app the way a person does, on a simulator whose photo library ends with test/notice.png.
final class WholeAppTests: XCTestCase {
    private let app = XCUIApplication()
    private let environment = ProcessInfo.processInfo.environment

    override func setUp() {
        continueAfterFailure = false
    }

    private func screenshot(_ name: String) {
        guard let folder = environment["KAMOMEMO_SCREENSHOTS"] else { return }
        let picture = XCUIScreen.main.screenshot().pngRepresentation
        try? picture.write(to: URL(fileURLWithPath: folder).appendingPathComponent("\(name).png"))
    }

    private func element(_ text: String, in application: XCUIApplication? = nil) -> XCUIElement {
        let found = NSPredicate(format: "label CONTAINS %@", text)
        return (application ?? app).descendants(matching: .any).matching(found).firstMatch
    }

    @discardableResult
    private func waitFor(_ text: String, _ seconds: TimeInterval = 20, line: UInt = #line) -> XCUIElement {
        let found = element(text)
        if !found.waitForExistence(timeout: seconds) {
            screenshot("failed-line-\(line)")
            print("SCREEN: \(app.debugDescription)")
            XCTFail("“\(text)” did not appear", line: line)
        }
        return found
    }

    private func button(_ label: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    private func tap(_ label: String, line: UInt = #line) {
        let found = button(label)
        if !found.waitForExistence(timeout: 10) {
            screenshot("failed-line-\(line)")
            print("SCREEN: \(app.debugDescription)")
            XCTFail("No button “\(label)”", line: line)
        }
        found.tap()
    }

    /// Scrolls down until the text is well on the screen, and the page has come to rest.
    @discardableResult
    private func scrollTo(_ text: String, line: UInt = #line) -> XCUIElement {
        let found = element(text)
        for _ in 0..<8 {
            if found.exists, app.frame.insetBy(dx: 0, dy: 60).contains(CGPoint(x: found.frame.midX, y: found.frame.midY)) { break }
            app.swipeUp(velocity: .slow)
            sleep(1)
        }
        return waitFor(text, line: line)
    }

    private func type(_ text: String, into field: String) {
        waitFor(field).tap()
        app.typeText(text)
    }

    /// Apple's photos say that they cannot be tapped, although a finger can.
    private func tapAt(_ element: XCUIElement) {
        element.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
    }

    /// The newest picture in the photo picker, which belongs to another app.
    private func choosePicture() {
        tap("Choose a picture")
        let photo = app.images.matching(NSPredicate(format: "label BEGINSWITH 'Photo'")).firstMatch
        XCTAssertTrue(photo.waitForExistence(timeout: 30), app.debugDescription)
        screenshot("2-picker")
        tapAt(photo)
        waitFor("こうざふりかえ", 60)
    }

    func test1ScanReadCopyAndSend() throws {
        app.launch()
        waitFor("Hello, little duck!", 60)
        screenshot("1-home")
        choosePicture()
        screenshot("3-vocab")
        XCTAssertFalse(button("Copy").isEnabled)
        element("口座振替").tap()
        waitFor("direct debit")
        screenshot("4-meaning")
        tap("Copy")
        waitFor("Copied")

        // The PC, as a new user would set it up.
        tap("Settings")
        waitFor("Not set up yet").tap()
        waitFor("1. The computer")
        type("127.0.0.1", into: "Host or IP address")
        // There is a 22 already.
        type("22", into: "Port")
        type(try XCTUnwrap(environment["KAMOMEMO_USER"]) + "\n", into: "User name")
        screenshot("5-settings")
        scrollTo("Create key").tap()
        let line = scrollTo("restrict,command=").label
        let folder = URL(fileURLWithPath: try XCTUnwrap(environment["KAMOMEMO_SSHD"]))
        try (line + "\n").write(to: folder.appendingPathComponent("authorized_keys"), atomically: true, encoding: .utf8)
        try "cat > \(folder.path)/received\n".write(to: folder.appendingPathComponent("clip"), atomically: true, encoding: .utf8)
        screenshot("6-key")
        tap("Back")
        scrollTo("Add a computer")
        tap("Back")

        // The word is still selected.
        waitFor("direct debit")
        tap("Copy to Arch")
        waitFor("Is this really Arch?")
        screenshot("7-fingerprint")
        tap("It matches")
        waitFor("Copied to Arch")
        XCTAssertEqual(try String(contentsOf: folder.appendingPathComponent("received"), encoding: .utf8), "口座振替")
    }

    func test2SentencesEditAndHistory() throws {
        app.launch()
        waitFor("Hello, little duck!", 60)
        choosePicture()
        tap("Sentence")
        waitFor("お申し込みは窓口までお越しください。").tap()
        screenshot("8-sentence")
        tap("Edit")
        waitFor("Done")
        screenshot("9-edit")
        tap("Done")
        waitFor("Vocab")

        // Closing the app must not lose anything.
        app.terminate()
        app.launch()
        waitFor("Hello, little duck!", 60)
        tap("History")
        waitFor("来月から電気料金")
        screenshot("10-history")
        element("来月から電気料金").tap()
        waitFor("口座振替")
        tap("History")
        tap("Delete all scans")
        tap("Delete all")
        waitFor("Nothing here yet")
        tap("Back")
        tap("Settings")
        scrollTo("About KamoMemo").tap()
        waitFor("Electronic Dictionary Research and Development Group")
        screenshot("11-about")
    }

    func test3AppearsInTheShareSheetOfPhotos() throws {
        app.launch()
        waitFor("Hello, little duck!", 60)
        let photos = XCUIApplication(bundleIdentifier: "com.apple.mobileslideshow")
        photos.launch()
        let share = photos.buttons["Share"].firstMatch
        // While Photos is still starting, it ignores taps.
        for _ in 1...4 where !share.exists {
            for title in ["Continue", "Not Now"] where photos.buttons[title].waitForExistence(timeout: 5) { photos.buttons[title].tap() }
            let photo = photos.images.matching(NSPredicate(format: "label BEGINSWITH 'Photo'")).allElementsBoundByIndex.last
            tapAt(try XCTUnwrap(photo, photos.debugDescription))
            _ = share.waitForExistence(timeout: 15)
        }
        XCTAssertTrue(share.exists, photos.debugDescription)
        share.tap()
        let entry = element("KamoMemo", in: photos)
        if !entry.waitForExistence(timeout: 20) {
            screenshot("failed-share")
            print("SCREEN: \(photos.debugDescription)")
            XCTFail("KamoMemo is not in the share sheet")
        }
        screenshot("12-share")
        // While the sheet is still loading, it ignores taps.
        for _ in 1...4 where app.state != .runningForeground {
            if entry.isHittable { entry.tap() }
            _ = app.wait(for: .runningForeground, timeout: 15)
        }
        XCTAssertEqual(app.state, .runningForeground)
        waitFor("口座振替", 60)
        screenshot("13-shared")
    }
}
