from unittest.mock import patch

import pytest

import api_smoke


@pytest.mark.parametrize("anonymous,authenticated,valid", [
    (401, (200, b'{"content":[],"page":0,"size":1,"hasNext":false}'), True),
    (404, (200, b'{}'), False),
    (200, (200, b'{}'), False),
    (401, (403, b'{}'), False),
    (401, (200, b'{}'), False),
])
def test_catalog_contract(anonymous, authenticated, valid):
    with patch.object(api_smoke, "request_result", return_value=(anonymous, b'{"errorCode":"TOKEN_MISSING"}')), \
         patch.object(api_smoke, "register_and_login", return_value=("user", None, "synthetic")), \
         patch.object(api_smoke, "authenticated_result", return_value=authenticated):
        if valid:
            api_smoke.check()
        else:
            with pytest.raises(RuntimeError):
                api_smoke.check()
