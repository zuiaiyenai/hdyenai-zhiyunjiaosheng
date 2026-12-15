"""Exercise the authenticated voice catalog on the isolated Compose backend."""
import json
from types import SimpleNamespace

from docker_fault_drill import authenticated_result, register_and_login, request_result, require_status


def check():
    args = SimpleNamespace(app_url="http://127.0.0.1:8081", request_timeout=10)
    path = "/voice_library/list?page=0&size=1"
    code, body = request_result(args.app_url + path)
    require_status("anonymous catalog", code, {401})
    if json.loads(body).get("errorCode") != "TOKEN_MISSING":
        raise RuntimeError("Unexpected authentication failure")
    _, _, token = register_and_login(args)
    code, body = authenticated_result(args, token, path)
    require_status("authenticated catalog", code, {200})
    page = json.loads(body)
    if (not isinstance(page.get("content"), list) or len(page["content"]) > 1
            or page.get("page") != 0 or page.get("size") != 1
            or not isinstance(page.get("hasNext"), bool)):
        raise RuntimeError("Invalid voice page")
    print("Voice catalog verified: anonymous 401, login, authenticated paginated 200")


if __name__ == "__main__":
    check()
