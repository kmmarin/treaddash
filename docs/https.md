# HTTPS with Let's Encrypt (DNS challenge)

> **Home network only.** This page sets up a certificate for a dashboard that is reachable on your own LAN. Nothing here
> needs an open port, port forwarding, UPnP or a cloud relay, and the project does not support putting the bridge on the
> internet. To look at the dashboard away from home, connect to your home network with a VPN.

The dashboard only serves over HTTPS (it refuses to start without a certificate unless you set
`allow_plain_http`). Because the bridge is LAN-only, use the **DNS-01 challenge**: Let's Encrypt checks a TXT
record in your DNS zone, so nothing has to be reachable from the internet.

You need a domain whose DNS is hosted by a provider with an API supported by a certbot DNS plugin
(`certbot-dns-<provider>`), and a name for the dashboard, e.g. `treaddash.example.com`.

## 1. Point the name at the bridge (LAN only)

Create an A record `treaddash.example.com -> 192.0.2.10` (the bridge's LAN address), either in your public zone
(a private address in public DNS only works inside your LAN) or only in your local DNS resolver / router.
Do **not** forward any ports to the bridge.

## 2. Get the certificate

On the bridge (or any machine; then copy the files):

```bash
sudo apt install certbot python3-certbot-dns-<provider>     # pick your provider's plugin
sudo install -m 0600 /dev/null /root/.secrets/dns.ini        # API token with DNS edit rights for this zone only
sudoedit /root/.secrets/dns.ini                              # format: see the plugin's documentation
sudo certbot certonly --dns-<provider> --dns-<provider>-credentials /root/.secrets/dns.ini \
     -d treaddash.example.com --deploy-hook /opt/treaddash/certbot-deploy-hook.sh
```

Use an API token limited to DNS edits on that one zone, never your account password.

## 3. Install it for the dashboard

The deploy hook (`bridge/certbot-deploy-hook.sh`, copy it to `/etc/letsencrypt/renewal-hooks/deploy/` so it also
runs on renewals) copies `fullchain.pem` and `privkey.pem` to `/etc/treaddash/certs/` (group `treaddash`, key
mode 0640) and restarts `treaddash-web`. Renewal runs automatically from certbot's systemd timer.

Make sure `domain` in `/etc/treaddash/config.json` is exactly the certificate name: it is also the only `Origin`
allowed to change data (tags, deletes).

## Alternatives

- Your own internal CA (e.g. `step-ca`, `mkcert`): install its root on your phones, put the issued certificate in
  `/etc/treaddash/certs/`.
- A reverse proxy (Caddy, nginx) in front, on your LAN: bind the dashboard to `127.0.0.1`, keep `allowed_networks` at
  `["loopback"]` and set `domain` to the proxy's name so the Origin check still matches. Note the allow-list then
  sees the proxy's address, not the phone's; restrict access in the proxy.
