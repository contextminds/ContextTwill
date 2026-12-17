# Prerequisites by system

Every system needs git, Docker, Docker Compose 2.24 or later, buildx 0.17 or later, and on Linux a kernel setting for the search engine. As root, leave out `sudo`.

If Docker is already installed and new enough, keep it. **At the end, on every system:**

```bash
docker compose version && docker buildx version && docker run --rm hello-world | head -2
```

## Linux: the kernel setting

Twill needs at least 262144. Many systems have more, so change it only if `sysctl -n vm.max_map_count` is lower. It must survive a restart, so write it to a file:

```bash
[ "$(sysctl -n vm.max_map_count)" -ge 262144 ] ||
  { echo 'vm.max_map_count=262144' | sudo tee /etc/sysctl.d/99-twill.conf && sudo sysctl -p /etc/sysctl.d/99-twill.conf; }
```

## Linux: using Docker without `sudo`

If you don't work as root: `sudo usermod -aG docker $USER`. This applies to new logins only. Over SSH, the next command is a new login. On the machine itself, run commands through `sg docker -c '<command>'` instead of asking the user to log out.

## Ubuntu and Debian

Use Docker's own packages, not the distribution's:

```bash
sudo apt-get update && sudo apt-get install -y ca-certificates curl git
sudo install -m 0755 -d /etc/apt/keyrings
. /etc/os-release
sudo curl -fsSL "https://download.docker.com/linux/$ID/gpg" -o /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/$ID ${UBUNTU_CODENAME:-$VERSION_CODENAME} stable" | sudo tee /etc/apt/sources.list.d/docker.list
sudo apt-get update && sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
```

## RHEL, Rocky, AlmaLinux, CentOS Stream and Fedora

For Fedora, replace `centos` with `fedora` in the address:

```bash
sudo dnf install -y dnf-plugins-core git
sudo dnf config-manager --add-repo https://download.docker.com/linux/centos/docker-ce.repo
sudo dnf install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
```

## Amazon Linux 2023

Its own packages have no Compose, and their buildx is too old (`compose build requires buildx 0.17.0 or later`). Install both from GitHub and compare the checksums. These versions are tested:

```bash
sudo dnf install -y git docker && sudo systemctl enable --now docker
case $(uname -m) in x86_64) c=x86_64 b=amd64;; aarch64) c=aarch64 b=arm64;; esac
cd "$(mktemp -d)"
curl -fsSLO "https://github.com/docker/compose/releases/download/v5.8.1/docker-compose-linux-$c"
curl -fsSL "https://github.com/docker/compose/releases/download/v5.8.1/docker-compose-linux-$c.sha256" | sha256sum -c -
curl -fsSLO "https://github.com/docker/buildx/releases/download/v0.39.1/buildx-v0.39.1.linux-$b"
curl -fsSL "https://github.com/docker/buildx/releases/download/v0.39.1/checksums.txt" | grep " \*\?buildx-v0.39.1.linux-$b$" | sha256sum -c -
sudo mkdir -p /usr/local/lib/docker/cli-plugins
sudo install -m 755 "docker-compose-linux-$c" /usr/local/lib/docker/cli-plugins/docker-compose
sudo install -m 755 "buildx-v0.39.1.linux-$b" /usr/local/lib/docker/cli-plugins/docker-buildx
```

## Other Linux systems

Follow [Docker's installation page](https://docs.docker.com/engine/install/) for the system, then run the check at the top.

**On a user's own Linux computer,** the README asks for Docker Engine 28 or later, so that Twill's port on `127.0.0.1` can't be reached from the local network.

## macOS

Docker Desktop, Colima or OrbStack, with at least 8 GB of memory for Docker. The user installs and starts it in phase 1. With Colima: `colima start --cpu 4 --memory 8 --disk 60`.

On Macs with Apple chips, the part that converts Office documents runs in emulation, so it's slower.

**Status:** not tested with these skills yet.

## Windows

Docker Desktop, with at least 8 GB of memory for Docker. The user installs and starts it in phase 1. Run all commands in Git Bash, which comes with Git for Windows.

**Status:** not tested with these skills yet.
