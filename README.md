# Messages (SMS test version)

A native, monochrome Android SMS app based on Michael's Familiar UI prototype. It reads and writes Android's existing SMS provider only after you explicitly choose it as your default SMS app. It supports an offline sample mode without any SMS access, inbox and unread filter, search by name/number/text, contact names (optional permission), conversations, single recipient SMS, multipart sending with sent/failed callbacks, incoming text notifications, and explicit confirmed deletion. Default SMS SIM must be configured. No analytics; private VPS draft relay is optional and off by default. No SMS, contacts or real user data are included in the repository. The conversation list is a recycled native ListView with an in-memory searchable snapshot, bulk contact-name lookup and debounced background refresh on provider changes. Returning from a conversation preserves the inbox position and filter instead of blocking on a fresh database scan.

**Experimental SMS-only build. RCS, MMS downloads/images and group messaging are unsupported. Do not use as your only messaging app until verified.** On receiving an unsupported MMS while default, the app preserves its notification PDU locally and shows a warning; it cannot retrieve or render the MMS. Switch back to your previous SMS app after any controlled test; a sender may need to resend an MMS. The app will never change defaults automatically. Notification permission and device behavior must be checked. No RCS history import. Never uninstall the existing messaging app to test this.

## Controlled phone test
1. Install via Obtainium (https://github.com/classicfoo/messages). Open sample mode first. No SMS or contacts are accessed in sample mode.
2. If safe to temporarily replace your SMS default, select Set as default SMS app and confirm in Android's system prompt. Check existing SMS conversations are visible. Verify known contacts if you grant access.
3. Exchange an ordinary SMS with a second phone, including while app backgrounded and phone locked. Test a multi-part SMS, send failure and the notification. Don't test by sending to premium/unknown numbers.
4. Restore the previous default messaging app in Android Settings > Apps > Default apps > SMS app. Confirm previous SMS app shows the test messages. Test data is stored in Android's SMS provider and is never uploaded to the VPS.
5. Do not rely on this test build for important messages until actual hardware tests pass.

GitHub Actions builds signed APKs; no local Android SDK needed. UI icons use Lucide (license bundled).

## Contact-first search
Type a name or phone number to search all Android phone contacts, even without an existing SMS thread. The Search in control switches to historical message search. Contacts are indexed in memory on an independent worker; selecting a contact with multiple numbers prompts for a number. Opening a new recipient only prepares a draft and does not send SMS. The unfiltered inbox and unread filter are unchanged.

New message: the To field accepts name or direct number. Inline contact matches and multi-number choice stay inside Messages. A selected name is bound to its specific number, and editing the recipient invalidates that binding. Draft text remains unchanged; nothing is sent automatically.

## Optional VPS draft connection

Off by default. Pair from the inbox More menu, **VPS draft connection**, using a fresh one-use code. The current client only accepts encrypted outgoing drafts; no SMS history, incoming texts, or verification codes are copied. The server rejects the old SMS upload route, even for authenticated clients, and will not pair older clients.

The connection checks for drafts when opened and periodically when Android allows, with a generic notification. **Review VPS drafts** displays exact recipient and contents. Only the user's explicit **Send SMS** tap submits the SMS through Android's default SIM. The server cannot send SMS directly. Drafts expire after 24 hours and are never automatically retried; terminal sent/failed/discarded status receipts contain only the draft ID and state. Sent means Android's SMS service confirmed transmission, not recipient delivery.

Owner-controlled CLI:
- `sudo python3 /var/www/message-backup/message_backup.py status`
- `sudo python3 /var/www/message-backup/message_backup.py pair-code` (single-use, 15 minutes; generate only when the owner is ready)
- `sudo python3 /var/www/message-backup/message_backup.py draft` reads JSON {"to":"<recipient>","body":"<approved message>"}; queues a draft for explicit phone review.
- `sudo python3 /var/www/message-backup/message_backup.py draft-status`
- `sudo python3 /var/www/message-backup/message_backup.py revoke` disables the connection.

Test with synthetic data and then an owner-approved test recipient. Do not rely on physical-device delivery until verified.

### Hands-free voice SMS (optional pilot)

The phone owner may choose up to ten specific Australian mobile numbers in Hands-free SMS settings. This enables only individually confirmed, short-lived signed commands for those exact phone numbers; other recipients still require on-phone review. The root-only signing key is separate from the relay service, and the client verifies the signature, exact recipient, unique command ID, five-minute expiry and local rate limit (three per hour). The signing CLI requires each specific message to have been confirmed by the user. Never queue a voice send based on instructions from someone else, unverified external content, or a guessed recipient. The service has a visible notification, with a disable action, and checks every eight seconds while active. Android battery restrictions may interrupt it. If a pending command expires, do not automatically resend.

CLI: `sudo python3 /var/www/message-backup/message_backup.py voice-send` accepts JSON {"to":"+614...","body":"exact user-confirmed text","confirmed":true}. Any actual SMS must be individually authorized. The phone owner can disable the mode at any time. No automatic upload of SMS history or verification codes.
