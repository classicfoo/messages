# Messages (SMS test version)

A native, monochrome Android SMS app based on Michael's Familiar UI prototype. It reads and writes Android's existing SMS provider only after you explicitly choose it as your default SMS app. It supports an offline sample mode without any SMS access, inbox and unread filter, search by name/number/text, contact names (optional permission), conversations, single recipient SMS, multipart sending with sent/failed callbacks, incoming text notifications, and explicit confirmed deletion. Default SMS SIM must be configured. No analytics; private VPS backup is optional and off by default. No SMS, contacts or real user data are included in the repository. The conversation list is a recycled native ListView with an in-memory searchable snapshot, bulk contact-name lookup and debounced background refresh on provider changes. Returning from a conversation preserves the inbox position and filter instead of blocking on a fresh database scan.

**Experimental SMS-only build. RCS, MMS downloads/images and group messaging are unsupported. Do not use as your only messaging app until verified.** On receiving an unsupported MMS while default, the app preserves its notification PDU locally and shows a warning; it cannot retrieve or render the MMS. Switch back to your previous SMS app after any controlled test; a sender may need to resend an MMS. The app will never change defaults automatically. Notification permission and device behavior must be checked. No RCS history import. Never uninstall the existing messaging app to test this.

## Controlled phone test
1. Install via Obtainium (https://github.com/classicfoo/messages). Open sample mode first. No SMS or contacts are accessed in sample mode.
2. If safe to temporarily replace your SMS default, select Set as default SMS app and confirm in Android's system prompt. Check existing SMS conversations are visible. Verify known contacts if you grant access.
3. Exchange an ordinary SMS with a second phone, including while app backgrounded and phone locked. Test a multi-part SMS, send failure and the notification. Don't test by sending to premium/unknown numbers.
4. Restore the previous default messaging app in Android Settings > Apps > Default apps > SMS app. Confirm previous SMS app shows the test messages. Test data is stored in Android's SMS provider unless you explicitly enable private VPS backup.
5. Do not rely on this test build for important messages until actual hardware tests pass.

GitHub Actions builds signed APKs; no local Android SDK needed. UI icons use Lucide (license bundled).

## Contact-first search
Type a name or phone number to search all Android phone contacts, even without an existing SMS thread. The Search in control switches to historical message search. Contacts are indexed in memory on an independent worker; selecting a contact with multiple numbers prompts for a number. Opening a new recipient only prepares a draft and does not send SMS. The unfiltered inbox and unread filter are unchanged.

New message: the To field accepts name or direct number. Inline contact matches and multi-number choice stay inside Messages. A selected name is bound to its specific number, and editing the recipient invalidates that binding. Draft text remains unchanged; nothing is sent automatically.

## Optional private VPS backup and reviewed outgoing drafts

Off by default. No real messages are copied in sample mode or without selecting Messages as the default SMS app and explicitly pairing. From the inbox's More menu choose **Private VPS backup** and enter a one-use code from the owner-controlled server. Enable once; queued standard sent/received SMS catch up when online using Android's network-constrained jobs (new SMS and successful sends trigger a job; periodic fallback). OS battery constraints can delay delivery. Deleted SMS are retained in the archive; pause stops future uploads but does not erase archived copies. No contacts, MMS, RCS or draft messages are archived.

Each record is encrypted on-device with a fresh AES-256-GCM key, wrapped using the pinned archive RSA public key. The VPS HTTPS API accepts encrypted writes only with a revocable per-device token (stored using Android Keystore), and has no archive-reading HTTP endpoint. The archive private key is root-only on the VPS, separate from the encrypted database. Only the owner-authorized local CLI can decrypt and search by sender, keyword or date. The backup includes sensitive messages and verification codes as ordinary message content; do not automatically forward them, log them, or use them without explicit requests. Server backups must retain the private key securely for recovery.

**Review VPS drafts** shows encrypted drafts queued locally on the VPS by the owner-approved agent; each is encrypted to the paired phone's key. The app shows the recipient and exact body and requires you to explicitly tap **Send SMS**. The server cannot send an SMS or issue a remote send command. Draft IDs are recorded locally before submitting to avoid duplicate sends if acknowledgment fails. A submitted draft means Android accepted an attempt; inspect the conversation to verify delivery.

Server source: `server/message_backup.py`; managed deployment location `/var/www/message-backup`. CLI on VPS via root:
- `sudo python3 /var/www/message-backup/message_backup.py status`
- `sudo python3 /var/www/message-backup/message_backup.py pair-code` (one use, 15 min; generate only when the owner is ready)
- `sudo python3 /var/www/message-backup/message_backup.py search --contains '<specific keyword>' --limit 10`
- `sudo python3 /var/www/message-backup/message_backup.py search --sender '<specific sender>' --limit 10`
- `sudo python3 /var/www/message-backup/message_backup.py draft` reads JSON {"to":"<recipient>","body":"<approved message>"} from stdin; queues for explicit phone review only.
- `sudo python3 /var/www/message-backup/message_backup.py draft-status`
- `sudo python3 /var/www/message-backup/message_backup.py revoke` stops server acceptance; archive remains.

Test with ordinary dummy SMS first. Verify the phone can pair, sync a test message, pause/resume, and review a queued test draft before relying on the service.
