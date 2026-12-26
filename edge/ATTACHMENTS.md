# Private attachments and voice · 0.7.1

## Current implementation

A microphone press opens a secure review surface. Permission is requested only when the user taps the permission action. Permission alone never starts recording. The controller saves a **separate private entry** after explicit review. The existing Journal draft and the three per-habit action slots survive. Enable the additional Journal shortcut in Settings.

Audio is mono, 16-bit little-endian PCM at 16 kHz, capped at four minutes (7,680,000 bytes) within the existing 8 MiB attachment bound. Pause releases the recorder. Stop closes capture before playback. Review supports audio, audio with manually entered transcription or notes, and text only. The text-only path writes no audio blob. The audio-only path uses a neutral body so the entry remains readable. The journal index receives the approved text only.

The transaction writes the entry, initial private policy, index and optional attachment together. The attachment format marker is `edge-voice-v1.s16le-16000-mono`. The entry owns the attachment via an existing cascading foreign key. A failed commit rolls back both records. Existing encrypted backup and recovery include them. The underlying file size limit still applies. Keep enough space for the journal and an encrypted backup. Temporary data lives in memory. The app wipes its recording, playback and handoff byte arrays on release or completion as appropriate. Managed text, platform audio buffers and older encrypted backups do not have a guaranteed physical erasure time.

### Transcription boundary

The production path never calls a general recognizer or sends private samples to a provider. Only availability is inspected. The isolated Android test can construct the [on-device speech service](https://developer.android.com/reference/android/speech/SpeechRecognizer) and check locale readiness where supported. Service availability does not establish privacy, accuracy, provider identity or offline behavior. Android’s [audio-source contract](https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_AUDIO_SOURCE) permits a recognizer without stream support to open the microphone instead. Do not infer support for simultaneous audio capture and transcription.

Qualify native recognition with **fictional** samples only. Test local language availability without triggering downloads, error and offline behavior, interruption, repeated sessions, provider permissions and delayed transmission. Keep private recognition blocked pending a defensible result. Never fall back to ordinary recognition. Compare with the separate Whisper experiment using the same samples. No speech engine or weight files have been added to Edge or Models.

## Future formats · design only

- **MM-01**. Import PDF documents as independent encrypted copies. Initially offer metadata and an explicit preview action. Keep text extraction, links, scripts, embedded actions, annotation and AI analysis disabled until separately reviewed.
- **MM-02**. For MP4, validate the container, stream count, dimensions, codecs and duration with bounded work. Offer local playback only after user action. Keep transcription and shared-media export separate. Larger files require a reviewed chunk format, quotas and restore limits.
- **MM-03**. Future audio, image and text handlers each declare the supported container, version, import limit and preview capabilities. Reject unrecognized content. Enforce decoded-size and Unicode bounds as well as file size. Leave OCR and annotation for later work.
- **MM-04**. Use the Android document picker with read-only access to one selected document. A picker provider might be remote. Explain that boundary and require a local source for offline-only operation. Never grant directory access. Treat names and MIME declarations as hints, never paths. Stream bounded bytes directly into encrypted staging, check signatures and structural limits, then atomically publish a copy or discard the staging area. No automatic opening, background upload, external viewer or file outside private storage.

Future attachment metadata should bind an immutable attachment ID to the entry, revision, display name, validated media type, byte length, format version and optional duration. Existing attachments need no speculative conversion. Any derived text or thumbnails inherit private status. A grant for journal text cannot authorize a separate attachment. Require a distinct field-level review, source revision, purpose and revocation behavior before passing selected data to an approved local model. Deletion removes the in-vault copy and derived data only. A separately retained original remains under the provider’s control.
