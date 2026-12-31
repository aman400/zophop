import Foundation
import UserNotifications

// Minimal native macOS UNUserNotificationCenter helper for ZopHop Desktop.
// Reads a JSON payload from stdin, posts a notification with click + inline reply + custom buttons,
// and writes the resulting user action JSON line to stdout.
struct ActionInput: Decodable {
    let id: String
    let label: String
    let isTextInput: Bool
    let placeholder: String
    let submitLabel: String
}

struct NotificationInput: Decodable {
    let id: String
    let title: String
    let body: String
    let chatId: String
    let actions: [ActionInput]
}

final class NotificationDelegate: NSObject, UNUserNotificationCenterDelegate {
    let semaphore = DispatchSemaphore(value: 0)
    var resultLine: String = ""

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let actionId = response.actionIdentifier
        if actionId == UNNotificationDefaultActionIdentifier {
            resultLine = "CLICK"
        } else if let textResponse = response as? UNTextInputNotificationResponse {
            let escaped = textResponse.userText
                .replacingOccurrences(of: "\n", with: " ")
                .replacingOccurrences(of: "\r", with: " ")
            resultLine = "ACTION:\(actionId)|\(escaped)"
        } else {
            resultLine = "ACTION:\(actionId)|"
        }
        completionHandler()
        semaphore.signal()
    }
}

let data = FileHandle.standardInput.readDataToEndOfFile()
guard let input = try? JSONDecoder().decode(NotificationInput.self, from: data) else {
    fputs("Invalid notification JSON\n", stderr)
    exit(2)
}

let center = UNUserNotificationCenter.current()
let delegate = NotificationDelegate()
center.delegate = delegate

let authSem = DispatchSemaphore(value: 0)
center.requestAuthorization(options: [.alert, .sound, .badge]) { granted, _ in
    if !granted { exit(3) }
    authSem.signal()
}
authSem.wait()

let categoryId = "zophop_\(input.id)"
let unActions: [UNNotificationAction] = input.actions.map { action in
    if action.isTextInput {
        return UNTextInputNotificationAction(
            identifier: action.id,
            title: action.label,
            options: [],
            textInputButtonTitle: action.submitLabel,
            textInputPlaceholder: action.placeholder
        )
    } else {
        return UNNotificationAction(
            identifier: action.id,
            title: action.label,
            options: [.foreground]
        )
    }
}
center.setNotificationCategories([
    UNNotificationCategory(identifier: categoryId, actions: unActions, intentIdentifiers: [], options: [])
])

let content = UNMutableNotificationContent()
content.title = input.title
content.body = input.body
content.sound = .default
content.categoryIdentifier = categoryId

let request = UNNotificationRequest(identifier: input.id, content: content, trigger: nil)
let addSem = DispatchSemaphore(value: 0)
center.add(request) { _ in addSem.signal() }
addSem.wait()

// Wait up to 60 seconds for user interaction on the Notification Center banner.
_ = delegate.semaphore.wait(timeout: .now() + 60)
if !delegate.resultLine.isEmpty {
    print(delegate.resultLine)
    fflush(stdout)
}
