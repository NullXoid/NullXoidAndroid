# Model acquisition and local chat

**Edge 0.5.0 (18) and Models 0.3.3 (7)** share catalog 2. Both label Gemma 4 E2B **Recommended for chat**. The recommendation is display metadata. It leaves the selected model, download permissions and all four file identities unchanged. An existing installation of the same model needs no new download.

Start with **Gemma 4 E2B · Mobile** for text conversations on the [tested S23 Ultra](S23-MODELS-047.md). **Qwen3 1.7B · INT4** is a smaller download. Edge disables thinking for Qwen3 during both token counting and generation. Both use at least 1,024 tokens with 256 reserved for output at that size. Larger selected profiles still apply. Neither changes the stored preference for Gemma 3.

In Edge, open **Screens → Settings** for model import, loading and diagnostics. The orb shows **Model ready** only after the local runtime loads a model. All four models are experimental. The [memory checks](JOURNAL.md#050-memory-checks) distinguish direct lookups from generated replies that use an approved fact. See the [conversation and journal checklist](JOURNAL.md#0410-conversation-checks) for tests of accuracy, corrections and sharing. Models 0.3.3 supports browser downloads and the downloaded-file picker.

**Advanced diagnostics** includes a five-turn conversation and a separate 100-turn exercise. Both use invented inputs. The [0.4.10 comparison](S23-RELIABILITY-0410.md) separates the long generation trial from the results of direct lookups in Discuss. [S23 reproduction and timing](S23-RELIABILITY-049.md) explains the Gemma 4 empty completion, how to read the counters and the limits of this test.

Install the owner-signed **NullXoid Edge Vault** APK. Install **NullXoid Models** if you want to download weights from the app. The downloader has its own Android ID and private files. The vault remains usable with the downloader removed.

| Model file | Exact publisher revision | Bytes | SHA-256 |
| --- | --- | ---: | --- |
| gemma3-270m-it-q8.litertlm | [litert-community/gemma-3-270m-it · 9d20932](https://huggingface.co/api/models/litert-community/gemma-3-270m-it/revision/9d2093270fb5aa49a986b49b5779d763dde7b630?blobs=true) | 304,005,120 | `757e9119fa5bd667a2774fb470ac4afcd3190a21c677f8e69a5d6bc908abdd63` |
| gemma3-1b-it-int4.litertlm | [litert-community/Gemma3-1B-IT · 6d54daa](https://huggingface.co/api/models/litert-community/Gemma3-1B-IT/revision/6d54daa71cfbffba6b2843c08eeb1a27e7430bf0?blobs=true) | 584,417,280 | `1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be` |
| gemma-4-E2B-it.litertlm | [litert-community/gemma-4-E2B-it-litert-lm · c6a1202](https://huggingface.co/api/models/litert-community/gemma-4-E2B-it-litert-lm/revision/c6a1202a829ddd234650c1adaebfa7215c935c8b?blobs=true) | 2,481,831,936 | `3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415` |
| Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm | [litert-community/Qwen3-1.7B · 3e71fdc](https://huggingface.co/api/models/litert-community/Qwen3-1.7B/revision/3e71fdc616e563401dead2e0992fbf39c79390f6?blobs=true) | 977,184,032 | `2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8` |

The checked-in catalog binds each model to its publisher, immutable revision, exact filename, byte count, license and LFS SHA-256. Both APKs compile the same generated catalog. The catalog checker reads public publisher metadata at the specified revisions. It does not need a token or download weights. The Gemma 3 packages require publisher access. The two newer artifacts were publicly downloadable under Apache 2.0 when checked on December 20, 2026.

## Import Gemma 4 or Qwen3

In **Screens → Settings → Models**, tap **Import model file** under the matching name. Choose the exact file from **Downloads**. Wait for **Load on CPU** before switching to another model. Edge checks the size and digest of its private copy. You can remove the Downloads copy afterward if you want to reclaim space. With both new originals and both private copies on the phone, allow about 6.92 GB for the files. Only one model runs at a time.

## Download the 1B model with your browser

**You can install the file directly in Edge.** In Edge, tap **Screens → Settings** and scroll to **Models**. On the older 0.3.1 screen chooser, tap **Models**. Open the following link in the phone browser where your Hugging Face account accepted access to **Gemma3-1B-IT**. Once the download finishes, tap **Import model file** under **Gemma 3 1B · INT4** in Edge. If the Android picker opens on **Recent**, open its menu and select **Downloads**, then choose `gemma3-1b-it-int4.litertlm`. When the row reads **Load on CPU**, the model is installed. [Download the 1B file](https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/6d54daa71cfbffba6b2843c08eeb1a27e7430bf0/gemma3-1b-it-int4.litertlm?download=true)

**NullXoid Models 0.3.3** includes the browser route for all four catalog models. Install the owner-signed Models update over the existing downloader. Keep the installed Edge app and its vault.

1. In Edge, find the model you want. Tap **Download with NullXoid Models**, then **Download in browser**. If you already have the file in Downloads, skip directly to step 3.
2. Use the signed-in browser to save the file. If the publisher denies access there, open the matching model page in that browser and check which account has access. Then retry **Download in browser**. [1B model page](https://huggingface.co/litert-community/Gemma3-1B-IT) · [270M model page](https://huggingface.co/litert-community/gemma-3-270m-it) · [Publisher’s gated download instructions](https://huggingface.co/docs/hub/main/en/models-gated#download-files)
3. When the download finishes, switch back to **NullXoid Models**. Tap **Choose downloaded file** and pick the matching `.litertlm` file in **Downloads**. Android may show **Recent** first. Models checks the file size and SHA-256 and returns a verified file to the requesting Edge app. Keep Models, then Edge, in the foreground while each verifies its copy.
4. When Edge displays **Load on CPU**, tap it. You may remove the browser and downloader copies after Edge finishes installing. Edge can load its own copy offline. Starting before the browser download, allow roughly 1.7 GiB free for the 1B file and the two apps’ copies.

Models 0.3.0 opens the publisher’s model page from its license button. Its in-app downloader uses a user-entered read token for gated files. In 0.3.1 that route is under **Advanced download options**. **Create read token** opens the publisher’s form prefilled for read access to the selected repository. In-app transfers can resume when the server confirms the same strong ETag and byte range. The downloader clears the token field when you begin the request or leave its screen. [Publisher’s token instructions](https://huggingface.co/docs/hub/security-tokens)

The signed-in browser manages its own credentials. The downloader reads only the document you choose. On handoff, Edge checks the other app’s identity and signing certificate, the requested revision and a single-use request nonce. Edge copies bounded bytes to its own staging directory and independently verifies their size and digest before installation. To delete an installed model, unload it and wait for native teardown.

The downloader has INTERNET permission. Edge has no INTERNET permission. The downloader's handoff provider is private, grants one exact read of an approved model to the paired Edge package, and checks the caller again during open. The apps do not use a shared UID. The downloader has no vault API, shared storage permission or inference runtime. This release supports the four catalogued CPU bundles. File import rejects other bytes.

## Try an encrypted conversation

1. Open **NullXoid Edge Vault** and unlock it. Complete the first-backup choice if shown. Open **Settings**, find **Models** and tap **Load on CPU** for an installed bundle. Once it is ready, open **Discuss**. After installation, you can do this in airplane mode.
2. In **Discuss**, enter a synthetic prompt such as “Name one color in a rainbow.” Tap **Send** and wait for the local reply. Enter a second line and leave it as a draft.
3. Tap **Lock vault** and unlock again. Open the selected chat to see the saved exchange and draft. If you have multiple bundles installed, load a different one on CPU to continue the same conversation. Tap the current conversation name to select an earlier conversation or choose **New conversation**.
