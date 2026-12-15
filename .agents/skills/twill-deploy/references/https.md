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
   TWILL_HOST=<hostname>
   sed "s/__HOSTNAME__/$TWILL_HOST/g" .agents/skills/twill-deploy/templates/tls.conf.head > data/apache/tls.conf
   awk -v host="$TWILL_HOST" '
   /^<VirtualHost \*:80>/ {on=1; print "<VirtualHost *:443>"; print "    ServerName " host; print "    SSLEngine on"; print "    SSLCertificateFile /etc/apache2/tls/fullchain.pem"; print "    SSLCertificateKeyFile /etc/apache2/tls/privkey.pem"; next}
   on {print}
   /^<\/VirtualHost>/ {on=0}' twill-apache/settings/httpd.conf >> data/apache/tls.conf
   ```

   The first command writes the general part and the redirect to HTTPS. The second adds the HTTPS site, made from Twill's own site definition. Always run both together.

3. **Publish the ports.** Add [override.server.yaml](../templates/override.server.yaml) to `compose.override.yaml` with `__HOSTNAME__` replaced. If LiteLLM's services are already in that file, put both under one `services:` key. Once the LiteLLM files from step 5 exist too, check with `docker compose --env-file local.env config --quiet`. Without them it fails with `env file … not found`.

4. **Test the configuration.** This needs Twill's images, so wait for the build:

   ```bash
   docker compose --env-file local.env run --rm --no-deps --entrypoint apache2ctl twill-apache configtest
   ```

   It must print `Syntax OK`.

`MCP_OAUTH_PUBLIC_ORIGIN` in the override matters: without it, Twill tells AI apps to sign in at `https://<hostname>:80`, which doesn't work.

## Without a provider firewall

Set this up before Twill's first start. `ufw` and `firewalld` don't help here: Docker's published ports go around them.

Copy [twill-firewall.service](../templates/twill-firewall.service) from your copy of Twill to the server's `/tmp` with `scp`, then run there:

```bash
echo 'ALLOW="<addresses from allow_ips, separated by spaces>"' | sudo tee /etc/twill-firewall.conf
sudo install -m 644 /tmp/twill-firewall.service /etc/systemd/system/
sudo systemctl daemon-reload && sudo systemctl enable --now twill-firewall
sudo iptables -S TWILL
```

The list must contain every address and end with `-A TWILL -j DROP`. It covers ports 80 and 443 on IPv4, which is where Twill is published. SSH isn't touched, so nobody gets locked out. The filter starts before Docker, so it's there right after a restart too.

### Prove that it blocks

Do this once Twill runs. Take everyone off the list for a moment, and look from the user's computer:

1. On the server:

   ```bash
   sudo cp -p /etc/twill-firewall.conf /etc/twill-firewall.conf.keep
   echo 'ALLOW="192.0.2.1"' | sudo tee /etc/twill-firewall.conf && sudo systemctl restart twill-firewall
   ```

2. On the user's computer, `curl -s -o /dev/null -m 6 https://<hostname>/; echo $?` must print `28`: blocked.
3. On the server, put the list back, **whatever step 2 printed:**

   ```bash
   sudo mv /etc/twill-firewall.conf.keep /etc/twill-firewall.conf && sudo systemctl restart twill-firewall && sudo iptables -S TWILL
   ```

4. The same `curl` must now print `0`.

If step 2 printed `0`, the filter doesn't work and Twill is open to the internet: stop `twill-apache` and find out why. Testing from the server or from a container proves nothing, because their requests can take another way.

## Adding HTTPS to a Twill that runs without it

When the certificate or the DNS name arrives later:

1. Do the certificate checks in [interview.md](interview.md#checks), then "Set it up" above, and the address filter if it's needed.
2. In `local.env`, set `TWILL_APACHE_HTTP_HOSTNAME=<hostname>` and `TWILL_APACHE_HTTP_PROTOCOL=https`.
3. `docker compose --env-file local.env up -d --wait`
4. Change `origin` in `answers.md` to `https://<hostname>`, repeat "Check" in [twill-deploy](../SKILL.md), and take HTTPS off the open questions.
5. Connect the apps with [twill-connect-apps](../../twill-connect-apps/SKILL.md). Accounts and workspaces stay as they are.

## Later

- **An address changed:** update the provider's firewall, or edit `/etc/twill-firewall.conf` and run `sudo systemctl restart twill-firewall && sudo iptables -S TWILL`. If that reports an error, an address is mistyped, and the old list stays in place.
- **A renewed certificate:** copy the two files again, then `docker compose --env-file local.env restart twill-apache`. Twill doesn't renew certificates.
- **After updating Twill:** generate `data/apache/tls.conf` again (step 2), because its HTTPS part is made from a file that may have changed. The whole update is in [updating.md](updating.md).
