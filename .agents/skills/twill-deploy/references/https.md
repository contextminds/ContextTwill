# HTTPS on a server

Twill's own web server (Apache) handles HTTPS with the user's certificate. Run everything here in Twill's folder on the target, with the hostname filled in.

## Set it up

1. **Copy the certificate files.** From the user's computer, with `<dir>` as Twill's folder:

   ```bash
   ssh <ssh> 'umask 077; mkdir -p <dir>/data/apache/tls'
   scp <certificate> <ssh>:<dir>/data/apache/tls/fullchain.pem
   scp <key> <ssh>:<dir>/data/apache/tls/privkey.pem
   ssh <ssh> 'chmod 600 <dir>/data/apache/tls/*.pem'
   ```

2. **Generate the Apache configuration:**

   ```bash
   export TWILL_HOST=<hostname>
   sed "s/__HOSTNAME__/$TWILL_HOST/g" .agents/skills/twill-deploy/templates/tls.conf.head > data/apache/tls.conf
   ```

   Then append the HTTPS site, made from Twill's own site definition:

   ```bash
awk -v host="$TWILL_HOST" '
/^<VirtualHost \*:80>/ {on=1; print "<VirtualHost *:443>"; print "    ServerName " host; print "    SSLEngine on"; print "    SSLCertificateFile /etc/apache2/tls/fullchain.pem"; print "    SSLCertificateKeyFile /etc/apache2/tls/privkey.pem"; next}
on {print}
/^<\/VirtualHost>/ {on=0}' twill-apache/settings/httpd.conf >> data/apache/tls.conf
   ```

3. **Publish the ports.** Add [override.server.yaml](../templates/override.server.yaml) to `compose.override.yaml` with `__HOSTNAME__` replaced. If LiteLLM's services are already in that file, put both under one `services:` key. Check with `docker compose --env-file local.env config --quiet`.

4. **Test the configuration** once the images are built:

   ```bash
   docker compose --env-file local.env run --rm --no-deps --entrypoint apache2ctl twill-apache configtest
   ```

   It must print `Syntax OK`.

`MCP_OAUTH_PUBLIC_ORIGIN` in the override matters: without it, Twill tells AI apps to sign in at `https://<hostname>:80`, which doesn't work.

## Without a provider firewall

Set this up before Twill's first start. `ufw` and `firewalld` don't help here: Docker's published ports go around them.

```bash
echo 'ALLOW="<addresses from allow_ips, separated by spaces>"' | sudo tee /etc/twill-firewall.conf
sudo cp .agents/skills/twill-deploy/templates/twill-firewall.service /etc/systemd/system/
sudo systemctl daemon-reload && sudo systemctl enable --now twill-firewall
sudo iptables -S TWILL
```

The list must contain every address and end with `-A TWILL -j DROP`. It covers ports 80 and 443 on IPv4, which is where Twill is published. SSH isn't touched, so nobody gets locked out.

After the start, check it from a place that isn't on the list, for example a phone without Wi-Fi: the page must not load.

## Later

- **An address changed:** update the provider's firewall, or edit `/etc/twill-firewall.conf` and run `sudo systemctl restart twill-firewall`.
- **A renewed certificate:** copy the two files again, then `docker compose --env-file local.env restart twill-apache`. Twill doesn't renew certificates.
- **After updating Twill:** generate `data/apache/tls.conf` again (step 2), because its HTTPS part is made from a file that may have changed.
