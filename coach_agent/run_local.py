"""Local IDE/CLI entry point. The service itself receives configuration via environment."""
import os
import re
from pathlib import Path

import uvicorn
import yaml

ROOT = Path(__file__).resolve().parent.parent


def apply_local_settings(env):
    private_file = ROOT / "config/application-local.yml"
    local = yaml.safe_load(private_file.read_text(encoding="utf-8-sig")) if private_file.exists() else {}
    spring = yaml.safe_load((ROOT / "src/main/resources/application.yml").read_text(encoding="utf8"))
    defaults = spring["moonshot"]["api"]
    private = (local or {}).get("moonshot", {}).get("api", {})
    for new, prop in (("MOONSHOT_API_KEY","key"),("MOONSHOT_BASE_URL","base-url"),("MOONSHOT_MODEL","model")):
        value = private.get(prop, defaults[prop])
        match = re.fullmatch(r"\$\{([^}:]+)(?::(.*))?}", str(value))
        if match:
            value = env.get(match[1], match[2] or "")
        env.setdefault(new, str(value))
    options = ROOT / "config/.env.coach"
    if options.exists():
        for line in options.read_text(encoding="utf-8-sig").splitlines():
            key, sep, value = line.partition("=")
            if sep and key in {"COACH_SERVICE_TOKEN", "COACH_JAVA_URL", "COACH_AGENT_PORT"}:
                env.setdefault(key,value.strip())
    env.setdefault("COACH_JAVA_URL","http://127.0.0.1:8081")


if __name__ == "__main__":
    apply_local_settings(os.environ)
    uvicorn.run("coach:app", host="127.0.0.1", port=int(os.getenv("COACH_AGENT_PORT","8094")), access_log=False)
