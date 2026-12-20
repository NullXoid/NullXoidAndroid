// Generated from edge/catalog/models.json by checks/generate-model-catalog.py.
package com.nullxoid.android.models.shared;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class ModelCatalog {
    private ModelCatalog() {}

    public static final int VERSION = 2;
    public static final String RECOMMENDED_ID = "gemma-4-e2b-it";
    public static final class Artifact {
        public final String id, title, repository, revision, filename, sha256, license;
        public final long bytes;

        private Artifact(String id, String title, String repository, String revision, String filename,
                         long bytes, String sha256, String license) {
            this.id = id;
            this.title = title;
            this.repository = repository;
            this.revision = revision;
            this.filename = filename;
            this.bytes = bytes;
            this.sha256 = sha256;
            this.license = license;
        }
    }

    public static final List<Artifact> MODELS = Collections.unmodifiableList(Arrays.asList(
            new Artifact("gemma-3-270m-q8", "Gemma 3 270M · Q8", "litert-community/gemma-3-270m-it", "9d2093270fb5aa49a986b49b5779d763dde7b630", "gemma3-270m-it-q8.litertlm", 304005120L, "757e9119fa5bd667a2774fb470ac4afcd3190a21c677f8e69a5d6bc908abdd63", "gemma"),
            new Artifact("gemma-3-1b-int4", "Gemma 3 1B · INT4", "litert-community/Gemma3-1B-IT", "6d54daa71cfbffba6b2843c08eeb1a27e7430bf0", "gemma3-1b-it-int4.litertlm", 584417280L, "1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be", "gemma"),
            new Artifact("gemma-4-e2b-it", "Gemma 4 E2B · Mobile", "litert-community/gemma-4-E2B-it-litert-lm", "c6a1202a829ddd234650c1adaebfa7215c935c8b", "gemma-4-E2B-it.litertlm", 2481831936L, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", "apache-2.0"),
            new Artifact("qwen3-1-7b-int4", "Qwen3 1.7B · INT4", "litert-community/Qwen3-1.7B", "3e71fdc616e563401dead2e0992fbf39c79390f6", "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm", 977184032L, "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8", "apache-2.0")
    ));

    public static Artifact byId(String id) {
        for (Artifact artifact : MODELS) if (artifact.id.equals(id)) return artifact;
        return null;
    }

    public static Artifact byDigest(String digest) {
        for (Artifact artifact : MODELS) if (artifact.sha256.equals(digest)) return artifact;
        return null;
    }
}
