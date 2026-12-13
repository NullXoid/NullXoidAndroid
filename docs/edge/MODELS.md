# Model acquisition and local chat

Install the owner-signed **NullXoid Edge Vault** APK. Install **NullXoid Models** if you want to download weights from the app. The downloader has its own Android ID and private files. The vault remains usable with the downloader removed.

| Model file | Exact publisher revision | Bytes | SHA-256 |
| --- | --- | ---: | --- |
| gemma3-270m-it-q8.litertlm | [litert-community/gemma-3-270m-it · 9d20932](https://huggingface.co/api/models/litert-community/gemma-3-270m-it/revision/9d2093270fb5aa49a986b49b5779d763dde7b630?blobs=true) | 304,005,120 | `757e9119fa5bd667a2774fb470ac4afcd3190a21c677f8e69a5d6bc908abdd63` |
| gemma3-1b-it-int4.litertlm | [litert-community/Gemma3-1B-IT · 6d54daa](https://huggingface.co/api/models/litert-community/Gemma3-1B-IT/revision/6d54daa71cfbffba6b2843c08eeb1a27e7430bf0?blobs=true) | 584,417,280 | `1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be` |

The checked-in catalog binds each model to its publisher, immutable revision, exact filename, byte count, Gemma license and LFS SHA-256. Both APKs compile the same generated catalog. The catalog checker reads public publisher metadata at the specified revisions. It does not need a token or download weights. On December 13, 2026, both publisher records listed automatic gated access and both exact weight URLs returned HTTP 401 to an unauthenticated HEAD request.

Open the publisher’s model page to sign in and accept its access terms. [Gemma 3 270M](https://huggingface.co/litert-community/gemma-3-270m-it) · [Gemma 3 1B](https://huggingface.co/litert-community/Gemma3-1B-IT)

If the 1B downloader shows **Publisher access was denied**, use the Hugging Face account that has access to `litert-community/Gemma3-1B-IT`. Open the token form in that browser, review the selected repository and read permission, then choose **Create token** and copy the entire `hf_` value. Paste it into **Optional Hugging Face read token** in NullXoid Models and tap **Download model**. The app clears the field after starting a request or leaving the screen. [Create a read token for the 1B model](https://huggingface.co/settings/tokens/new?tokenType=fineGrained&displayName=NullXoid-1B&repos=model%3Alitert-community%2FGemma3-1B-IT&repoPermissions=repo.content.read) · [Publisher’s token instructions](https://huggingface.co/docs/hub/security-tokens)

To use the signed-in browser directly, save the pinned file, then open **Import model file** on the matching 1B row and select it in **Downloads**. [Download gemma3-1b-it-int4.litertlm](https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/6d54daa71cfbffba6b2843c08eeb1a27e7430bf0/gemma3-1b-it-int4.litertlm?download=true)

1. In Edge, find a model and choose **Download with NullXoid Models**. Use the publisher button to review the model's access and license requirements. If Hugging Face requires authentication, obtain access and enter a read token into the downloader. The downloader keeps it in memory for that request and sends it only on the initial request to the approved publisher origin.
2. Choose **Download model**. Keep that screen open. If interrupted, open the model again and choose **Resume download**. A partial download resumes only when the server confirms the same strong ETag and the requested byte range. A complete 200 response restarts from byte zero. The downloader validates the final size and SHA-256.
3. Choose **Return verified model to Edge**. Edge checks the paired app's identity, its Android signing certificate, the requested revision and a one-use request nonce. It reads a single URI under a temporary grant, copies bounded bytes into its own staging directory and independently verifies the installed artifact. The two apps have separate copies, so allow space for both copies plus staging. You can remove the downloader copy once Edge confirms the import.
4. Alternatively choose **Import model file** and select the matching licensed file in Downloads. Both paths use the same validation and atomic install. To delete an installed model, unload it and wait for native teardown. A stalled native session must be closed before deletion.
5. Unlock the vault and load an installed model on CPU to use protected local chat. The vault stores chat drafts, conversation selection and completed turns. The chat keeps a bounded amount of recent text for the 512-token model configuration. Messages are limited to 280 UTF-8 bytes and generation to 128 output tokens. Stop, lock and model switching invalidate pending private output. The two original sample prompts remain available independently.

The downloader has INTERNET permission. Edge has no INTERNET permission. The downloader's handoff provider is private, grants one exact read of an approved model to the paired Edge package, and checks the caller again during open. The apps do not use a shared UID. The downloader has no vault API, shared storage permission or inference runtime. This release supports the two catalogued CPU bundles. File import rejects other bytes.

## Try an encrypted conversation

1. Open **NullXoid Edge Vault** and unlock it. If you see **Create encrypted backup** and **Continue without a backup**, finish either choice to reveal **New journal entry** and **Private chat** above **Models**. Under **Models**, tap **Load on CPU** for an installed bundle. After installation, you can do this in airplane mode.
2. Under **Private chat**, enter a synthetic prompt such as “Name one color in a rainbow.” Tap **Send privately**. The completed reply appears under **Edge**. Enter a second line and leave it as a draft.
3. Tap **Lock vault** and unlock again. Open the selected chat to see the saved exchange and draft. If you have both bundles installed, load the other one on CPU to continue the same conversation. **New chat** starts a separate transcript, and **Previous chat** returns to the earlier one.
