"""Verify V16 against a private V15 snapshot using only the packaged Flyway libraries."""
import hashlib
import os
import re
import subprocess
import tempfile
import zipfile
from datetime import datetime
from pathlib import Path

from verify_stack import ROOT, isolated_db, mysql

SOURCE = "zhiyunjiaos"
JAVA = """
import org.flywaydb.core.Flyway;
class VerifyMigration {
    public static void main(String[] args) {
        var flyway = Flyway.configure().locations(args[1])
            .dataSource(args[0], System.getenv("VERIFY_USER"), System.getenv("VERIFY_PASSWORD")).load();
        var pending = flyway.info().pending();
        if (pending.length != 1 || !pending[0].getVersion().toString().equals("16"))
            throw new IllegalStateException("Expected exactly V16 pending");
        var result = flyway.migrate();
        flyway.validate();
        if (result.migrationsExecuted != 1) throw new IllegalStateException("Expected one migration");
    }
}
"""


def inventory(db):
    names = mysql(f"SELECT table_name FROM information_schema.tables WHERE table_schema='{db}' AND table_type='BASE TABLE' ORDER BY table_name").splitlines()
    result = {}
    for name in names:
        if name.startswith("coach_") or name == "flyway_schema_history":
            continue
        assert re.fullmatch(r"[a-zA-Z0-9_]+", name)
        result[name] = mysql(f"SELECT COUNT(*) FROM {db}.`{name}`")
    return result


def verify():
    defaults = Path(os.environ["COACH_VERIFY_MYSQL_DEFAULTS"]).resolve(strict=True)
    assert mysql("SELECT @@port") == "3309"
    previous = mysql(f"SELECT version, type, IFNULL(checksum,0),success FROM {SOURCE}.flyway_schema_history ORDER BY installed_rank")
    assert previous.splitlines()[-1].startswith("15\t")
    assert not mysql(f"SELECT table_name FROM information_schema.tables WHERE table_schema='{SOURCE}' AND LEFT(table_name,6)='coach_'")
    before = inventory(SOURCE)
    backup = Path(os.environ["COACH_VERIFY_BACKUP_DIR"]) / datetime.now().strftime("zhiyunjiaos-before-coach-%Y%m%d-%H%M%S.sql")
    with backup.open("xb") as output:
        subprocess.run(["mysqldump", "--defaults-file="+str(defaults), "--single-transaction", "--no-tablespaces",
                        "--set-gtid-purged=OFF", "--skip-add-drop-table", "--hex-blob", SOURCE], stdout=output, check=True)
    print("Backup",backup.name,"SHA256",hashlib.sha256(backup.read_bytes()).hexdigest(),flush=True)
    with isolated_db() as (db,user,password,port), tempfile.TemporaryDirectory() as folder:
        root=Path(folder)
        # Restore with the temporary schema-only account. No admin privileges during import.
        env=dict(os.environ, MYSQL_PWD=password)
        with backup.open("rb") as data:
            subprocess.run(["mysql","--no-defaults","-h127.0.0.1","-P"+str(port),"-u"+user,db],env=env,stdin=data,check=True)
        assert inventory(db)==before
        with zipfile.ZipFile(next((ROOT/"target").glob("tts-*-SNAPSHOT.jar"))) as jar:
            for entry in jar.namelist():
                if entry.startswith("BOOT-INF/lib/") and entry.endswith(".jar"):
                    (root/Path(entry).name).write_bytes(jar.read(entry))
        (root/"VerifyMigration.java").write_text(JAVA,encoding="utf8")
        subprocess.run(["java","-cp",str(root/"*"),str(root/"VerifyMigration.java"),
                        f"jdbc:mysql://127.0.0.1:{port}/{db}?allowPublicKeyRetrieval=true&useSSL=false",
                        "filesystem:"+(ROOT/"src/main/resources/db/migration").as_posix()],
                       env=dict(os.environ,VERIFY_USER=user,VERIFY_PASSWORD=password),check=True)
        after=mysql(f"SELECT version, type, IFNULL(checksum,0),success FROM {db}.flyway_schema_history ORDER BY installed_rank")
        assert after.splitlines()[:-1]==previous.splitlines() and after.splitlines()[-1].startswith("16\t")
        assert inventory(db)==before and inventory(SOURCE)==before
        assert mysql(f"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='{db}' AND LEFT(table_name,6)='coach_'")=="4"
        print("V15 clone -> V16, original history and row counts preserved for",len(before),"business tables.")


if __name__=="__main__":
    verify()
