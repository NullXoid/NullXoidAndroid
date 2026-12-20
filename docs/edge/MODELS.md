# Model acquisition and local chat

The [S23 Ultra comparison for 0.4.7](S23-MODELS-047.md) found Gemma 4 E2B promising at a 1,024-token context. It failed at 512 on this runtime. The temporary benchmark ran separately. The current Edge and Models catalog still contains only the two Gemma 3 files.

In Edge, open **Screens → Settings** for model import, loading and diagnostics. An update keeps installed model files in place. The orb shows **Model ready** only after the local runtime loads a model. Both existing Gemma artifacts are experimental. Keep both available for comparison. The [0.4.6 phone checks](VERIFICATION.md#conversation-and-empty-reply-checks) distinguish completion, conversation recall, journal sharing and factual accuracy. A successful trial does not qualify a model for general use. See [model profiles and the phone checklist](JOURNAL.md). Models 0.3.1 still supports a signed-in browser and the downloaded-file picker.


Install the owner-signed **NullXoid Edge Vault** APK. Install **NullXoid Models** if you want to download weights from the app. The downloader has its own Android ID and private files. The vault remains usable with the downloader removed.

| Model file | Exact publisher revision | Bytes | SHA-256 |
| --- | --- | ---: | --- |
| gemma3-270m-it-q8.litertlm | [litert-community/gemma-3-270m-it · 9d20932](https://huggingface.co/api/models/litert-community/gemma-3-270m-it/revision/9d2093270fb5aa49a986b49b5779d763dde7b630?blobs=true) | 304,005,120 | `757e9119fa5bd667a2774fb470ac4afcd3190a21c677f8e69a5d6bc908abdd63` |
| gemma3-1b-it-int4.litertlm | [litert-community/Gemma3-1B-IT · 6d54daa](https://huggingface.co/api/models/litert-community/Gemma3-1B-IT/revision/6d54daa71cfbffba6b2843c08eeb1a27e7430bf0?blobs=true) | 584,417,280 | `1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be` |

The checked-in catalog binds each model to its publisher, immutable revision, exact filename, byte count, Gemma license and LFS SHA-256. Both APKs compile the same generated catalog. The catalog checker reads public publisher metadata at the specified revisions. It does not need a token or download weights. On December 13, 2026, both publisher records listed automatic gated access and both exact weight URLs returned HTTP 401 to an unauthenticated HEAD request.

## Download the 1B model with your browser

**You can install the file directly in Edge.** In Edge, tap **Screens → Settings** and scroll to **Models**. On the older 0.3.1 screen chooser, tap **Models**. Open the following link in the phone browser where your Hugging Face account accepted access to **Gemma3-1B-IT**. Once the download finishes, tap **Import model file** under **Gemma 3 1B · INT4** in Edge. If the Android picker opens on **Recent**, open its menu and select **Downloads**, then choose `gemma3-1b-it-int4.litertlm`. When the row reads **Load on CPU**, the model is installed. [Download the 1B file](https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/6d54daa71cfbffba6b2843c08eeb1a27e7430bf0/gemma3-1b-it-int4.litertlm?download=true)

**NullXoid Models 0.3.1** includes the browser route for either catalog model. Install the owner-signed Models update over the existing downloader. Keep the installed Edge app and its vault.

1. In Edge, find the model you want. Tap **Download with NullXoid Models**, then **Download in browser**. If you already have the file in Downloads, skip directly to step 3.
2. Use the signed-in browser to save the file. If the publisher denies access there, open the matching model page in that browser and check which account has access. Then retry **Download in browser**. [1B model page](https://huggingface.co/litert-community/Gemma3-1B-IT) · [270M model page](https://huggingface.co/litert-community/gemma-3-270m-it) · [Publisher’s gated download instructions](https://huggingface.co/docs/hub/main/en/models-gated#download-files)
3. When the download finishes, switch back to **NullXoid Models**. Tap **Choose downloaded file** and pick the matching `.litertlm` file in **Downloads**. Android may show **Recent** first. Models checks the file size and SHA-256 and returns a verified file to the requesting Edge app. Keep Models, then Edge, in the foreground while each verifies its copy.
4. When Edge displays **Load on CPU**, tap it. You may remove the browser and downloader copies after Edge finishes installing. Edge can load its own copy offline. Starting before the browser download, allow roughly 1.7 GiB free for the 1B file and the two apps’ copies.

Models 0.3.0 opens the publisher’s model page from its license button. Its in-app downloader uses a user-entered read token for gated files. In 0.3.1 that route is under **Advanced download options**. **Create read token** opens the publisher’s form prefilled for read access to the selected repository. In-app transfers can resume when the server confirms the same strong ETag and byte range. The downloader clears the token field when you begin the request or leave its screen. [Publisher’s token instructions](https://huggingface.co/docs/hub/security-tokens)

The signed-in browser manages its own credentials. The downloader reads only the document you choose. On handoff, Edge checks the other app’s identity and signing certificate, the requested revision and a single-use request nonce. Edge copies bounded bytes to its own staging directory and independently verifies their size and digest before installation. To delete an installed model, unload it and wait for native teardown.

The downloader has INTERNET permission. Edge has no INTERNET permission. The downloader's handoff provider is private, grants one exact read of an approved model to the paired Edge package, and checks the caller again during open. The apps do not use a shared UID. The downloader has no vault API, shared storage permission or inference runtime. This release supports the two catalogued CPU bundles. File import rejects other bytes.

## Try an encrypted conversation

1. Open **NullXoid Edge Vault** and unlock it. Complete the first-backup choice if shown. Open **Settings**, find **Models** and tap **Load on CPU** for an installed bundle. Once it is ready, open **Discuss**. After installation, you can do this in airplane mode.
2. In **Discuss**, enter a synthetic prompt such as “Name one color in a rainbow.” Tap **Send** and wait for the local reply. Enter a second line and leave it as a draft.
3. Tap **Lock vault** and unlock again. Open the selected chat to see the saved exchange and draft. If you have both bundles installed, load the other one on CPU to continue the same conversation. Tap the current conversation name to select an earlier conversation or choose **New conversation**.
