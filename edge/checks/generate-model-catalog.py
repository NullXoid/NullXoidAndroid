"""Generate the small catalog compiled into both APKs from the publisher-checked bundle."""
import argparse
import json
from pathlib import Path

root = Path(__file__).resolve().parents[1]
out = root / "shared/src/main/java/com/nullxoid/android/models/shared/ModelCatalog.java"
catalog = json.loads((root / "catalog/models.json").read_text(encoding="utf-8"))
if catalog["schemaVersion"] != 1:
    raise ValueError("Unsupported catalog schema")
if sum(m["id"] == catalog["recommendedModelId"] for m in catalog["models"]) != 1:
    raise ValueError("Recommendation must identify one catalog artifact")
fields = ("id", "title", "repository", "revision", "filename", "bytes", "sha256", "license")

def java_value(value):
    return f"{value}L" if isinstance(value, int) else json.dumps(value, ensure_ascii=False)

records = ["            new Artifact(" + ", ".join(java_value(m[f]) for f in fields) + ")"
           for m in catalog["models"]]
java = """// Generated from edge/catalog/models.json by checks/generate-model-catalog.py.
package com.nullxoid.android.models.shared;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class ModelCatalog {
    private ModelCatalog() {}

    public static final int VERSION = %d;
    public static final String RECOMMENDED_ID = %s;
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
%s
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
""" % (catalog["catalogVersion"], java_value(catalog["recommendedModelId"]), ",\n".join(records))
parser = argparse.ArgumentParser()
parser.add_argument("--check", action="store_true")
if parser.parse_args().check:
    if out.read_text(encoding="utf-8") != java:
        raise SystemExit("The compiled model catalog does not match models.json")
else:
    out.write_text(java, encoding="utf-8")
