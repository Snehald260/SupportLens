"""Upload the bundled sample guides; skip filenames already in the knowledge base."""
import argparse
import json
import urllib.request
import uuid
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", default="http://localhost:8080")
    args = parser.parse_args()
    url = args.url.rstrip("/") + "/api/documents"
    with urllib.request.urlopen(url, timeout=30) as response:
        existing = {d["filename"] for d in json.load(response)}
    for path in sorted(Path(__file__).resolve().parent.parent.joinpath("sample-docs").glob("*.md")):
        if path.name == "README.md" or path.name in existing:
            continue
        boundary = uuid.uuid4().hex
        body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{path.name}"\r\n'
                'Content-Type: text/markdown\r\n\r\n').encode() + path.read_bytes() + f'\r\n--{boundary}--\r\n'.encode()
        request = urllib.request.Request(url, data=body, headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
        with urllib.request.urlopen(request, timeout=180) as response:
            print(json.load(response))


if __name__ == "__main__":
    main()
