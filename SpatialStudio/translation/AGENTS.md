# Built-in translation service

Own translation preferences, language direction, independent service requests, on-device OCR, and DeepSeek credential encryption. Do not depend on PICO, the guest, the app, or the window host. Never create windows or Linux processes, read the clipboard, or log requests, responses, images, or credentials.

## Requests and privacy

- Send text only to the corresponding service after the user explicitly requests translation, expands that service in text recognition mode, or requests read-aloud. Use bounded Bing MP3 requests for read-aloud. Never write audio files.
- OCR uses Chinese and Latin models bundled in the APK. Never upload screenshots.
- Bound network timeouts, response sizes, and concurrency. Canceled or stale requests must not overwrite newer results. Report web service failures accurately; never switch to an undeclared service.

## DeepSeek credentials

- While editing a key, enforce only the 512-character limit and save it encrypted. No `/models` call, other prevalidation, or validation button. Version asynchronous saves by entry to keep older queued writes from overwriting new input. Hiding the field or toggling DeepSeek must not cancel persistence or clear credentials.
- Only a real translation checks for an empty key, request header safety, and actual authentication. Direct users to settings for empty keys. Show errors on the DeepSeek card.
- Expose only the first and last four characters and masking asterisks in the UI preview. Never store drafts in `SavedState`. Keep credentials only in `noBackupFilesDir`, protected by `AndroidKeyStore` AES/GCM. Exclude them from ordinary settings, backups, and logs.

## Languages and OCR

The language enum provides stable service codes, Chinese and English names, separate Bing codes, and read-aloud voices. Support automatic selection and 20 languages. Let the service detect an automatic source. Local script detection determines only the automatic target and voice. Default to translation between Chinese and English. Apply an explicit target to all three services and to reading results aloud. Language options neither extend Chinese/Latin OCR coverage nor imply on-device verification of every web service or voice.

Use `OCR_EMPTY` for successful recognition with no text, distinct from recognition errors. The host displays "No text recognized". Never send an empty translation request. Paste triggers local OCR; Enter triggers text translation. Isolate cancellations and late results by operation version.
