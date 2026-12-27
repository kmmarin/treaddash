#!/usr/bin/env python3
"""One-time Dropbox link for automatic uploads (optional). Run it ON THE BRIDGE as root:

    sudo python3 /opt/treaddash/dropbox_setup.py

It asks for your own Dropbox app's key and secret (create one at dropbox.com/developers: scoped access,
files.content.write + files.metadata.read), shows Dropbox's "Allow" page URL, asks for the code Dropbox shows,
swaps it for a long-lived refresh token and writes {app_key, app_secret, refresh_token} to the dropbox_config path
from /etc/treaddash/config.json (default /etc/treaddash/dropbox.json, owner root, group treaddash, mode 0640).
Nothing is printed. HealthFit (iOS) can import from the Apps/HealthFitExporter folder and upload to Strava.
"""
import getpass, grp, json, os, sys, urllib.parse, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from treaddash_config import CFG  # noqa: E402

FOLDER = "/Apps/HealthFitExporter"


def main():
    if os.geteuid() != 0:
        sys.exit("run as root (the file is written root:treaddash 0640)")
    key = input("Dropbox app key: ").strip()
    secret = getpass.getpass("Dropbox app secret (hidden): ").strip()
    url = "https://www.dropbox.com/oauth2/authorize?" + urllib.parse.urlencode(
        {"client_id": key, "response_type": "code", "token_access_type": "offline"})
    print("\nOpen this URL in a browser, click Allow, then copy the code it shows:\n" + url + "\n")
    code = getpass.getpass("Code from Dropbox (hidden): ").strip()
    data = urllib.parse.urlencode({"code": code, "grant_type": "authorization_code",
                                   "client_id": key, "client_secret": secret}).encode()
    with urllib.request.urlopen("https://api.dropboxapi.com/oauth2/token", data, timeout=30) as r:
        tok = json.load(r)
    if "refresh_token" not in tok:
        sys.exit("Dropbox returned no refresh token (keys: %s)" % ", ".join(k for k in tok if "token" not in k))
    req = urllib.request.Request("https://api.dropboxapi.com/2/files/list_folder", json.dumps({"path": FOLDER}).encode(),
                                 {"Authorization": "Bearer " + tok["access_token"], "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            print("OK: the app can see %s (%d items)" % (FOLDER, len(json.load(r)["entries"])))
    except Exception as e:  # folder may not exist yet; the first upload creates it
        print("note: could not list %s (%s) - fine if it does not exist yet" % (FOLDER, e))
    out = CFG["dropbox_config"]
    fd = os.open(out + ".tmp", os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o640)
    with os.fdopen(fd, "w") as f:
        json.dump({"app_key": key, "app_secret": secret, "refresh_token": tok["refresh_token"]}, f)
    os.chown(out + ".tmp", 0, grp.getgrnam("treaddash").gr_gid)
    os.replace(out + ".tmp", out)
    print("Saved %s. The next workout upload will go to Dropbox %s." % (out, FOLDER))


if __name__ == "__main__":
    main()
