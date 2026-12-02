"""Create a local Compose environment with freshly generated secrets."""
from pathlib import Path
from secrets import token_hex


ROOT = Path(__file__).resolve().parents[1]


def read_env(path=ROOT / ".env"):
    return dict(line.split("=", 1) for line in path.read_text(encoding="utf-8").splitlines()
                if line and not line.lstrip().startswith("#") and "=" in line)


if __name__ == "__main__":
    path = ROOT / ".env"
    try:
        with path.open("x", encoding="utf-8") as stream:
            for line in (ROOT / ".env.example").read_text(encoding="utf-8").splitlines():
                if any(line.endswith(suffix) for suffix in ("PASSWORD=", "TOKEN=")):
                    line += token_hex(24)
                stream.write(line + "\n")
    except FileExistsError:
        print(".env already exists")
    else:
        print("Created .env with random local credentials")
