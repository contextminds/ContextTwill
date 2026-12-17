"""Structure and template checks for the deployment skills.

Run from the repository root: uvx --with pyyaml pytest .agents/tests -q
"""

import json
from pathlib import Path
import re
import subprocess
import zipfile

import pytest
import yaml

ROOT = Path(__file__).resolve().parents[2]


def skill_dirs():
    """Every deployment skill, plus the assistant skill for end users' apps."""
    return sorted(p for p in (ROOT / ".agents/skills").glob("twill-*/")) + [ROOT / "skills/twill-assistant-tools"]


def frontmatter(path):
    return yaml.safe_load(path.read_text().split("---\n", 2)[1])


@pytest.mark.parametrize("d", skill_dirs(), ids=lambda d: d.name)
def test_frontmatter_and_size(d):
    meta = frontmatter(d / "SKILL.md")
    assert meta["name"] == d.name
    assert 0 < len(meta["description"]) <= 1024
    assert len((d / "SKILL.md").read_text().splitlines()) < 300


@pytest.mark.parametrize("d", skill_dirs(), ids=lambda d: d.name)
def test_linked_files_exist(d):
    for md in d.rglob("*.md"):
        for target in re.findall(r"\]\((?!https?:|#|mailto:)([^)#]+)", md.read_text()):
            assert (md.parent / target).exists(), f"{md}: {target}"


def test_assistant_skill_matches_current_overview_limits():
    text = (ROOT / "skills/twill-assistant-tools/SKILL.md").read_text()
    assert "at most 100 items per call" not in text
    assert "up to 500 with `limit`" in text and 'itemView: "lean"' in text


def test_assistant_skill_explains_item_links():
    text = (ROOT / "skills/twill-assistant-tools/SKILL.md").read_text()
    section = text.split("<links_to_items>")[1].split("</links_to_items>")[0]
    assert "`itemLinkPrefix`" in section and "exactly as given" in section
    assert "no `itemLinkPrefix`" in section


DEPLOY = ROOT / ".agents/skills/twill-deploy"
LLM = ROOT / ".agents/skills/twill-connect-llm"
LITELLM_IMAGE = (
    "ghcr.io/berriai/litellm:v1.112.2"
    "@sha256:3c608333c550304e7fbfa2bcfc0cb9d6a901bba99d9b797d0ea1e3dcb268ed6f"
)


def test_litellm_override_is_pinned_and_private():
    services = yaml.safe_load((LLM / "templates/override.litellm.yaml").read_text())["services"]
    assert services["litellm"]["image"] == LITELLM_IMAGE
    assert services["litellm"]["ports"] == ["127.0.0.1:4000:4000"]
    assert "ports" not in services["litellm-db"]
    assert all("docker.sock" not in str(s) for s in services.values())


def test_litellm_config_has_two_models_and_no_secrets():
    config = yaml.safe_load((LLM / "templates/litellm-config.yaml").read_text())
    assert [m["model_name"] for m in config["model_list"]] == ["basic", "pro"]
    assert all(m["litellm_params"]["api_key"].startswith("os.environ/") for m in config["model_list"])
    assert config["litellm_settings"]["request_timeout"] >= 900


def test_check_request_asks_about_the_pdf():
    body = json.loads((LLM / "templates/check-request.json").read_text())
    parts = body["input"][0]["content"]
    assert [p["type"] for p in parts] == ["input_file", "input_text"]
    assert parts[0]["file_data"].startswith("data:application/pdf;base64,")
    assert body["store"] is False and body["reasoning"]["effort"] in ("low", "high")


ANSWER_FIELDS = [
    "phase", "target", "ssh", "hostname", "certificate", "certificate_key", "allow_ips", "firewall",
    "http_port", "origin", "checkout_dir", "existing_checkout", "apps", "chatgpt_plan", "llm_connection",
    "llm_provider", "llm_gateway_url", "llm_basic_model", "llm_pro_model", "llm_monthly_limit_usd", "bedrock_region",
    "bedrock_family", "permissions", "workspace_id",
]


def test_answers_template_has_every_field():
    text = (DEPLOY / "templates/answers.md").read_text()
    for field in ANSWER_FIELDS:
        assert re.search(rf"^{field}:", text, re.M), field
    assert "## Log" in text and "## Open questions" in text


def test_answers_template_never_holds_secrets():
    text = (DEPLOY / "templates/answers.md").read_text()
    assert not re.search(r"^\S*(key_id|api_key|secret|password|master_key):", text, re.M | re.I)


def filled_env(tmp_path):
    env = tmp_path / "local.env"
    env.write_text((DEPLOY / "templates/local.env").read_text().replace("__GENERATE__", "0" * 64))
    return env


def compose_config(env, *files):
    command = ["docker", "compose", "--env-file", str(env)]
    for file in files:
        command += ["-f", str(file)]
    result = subprocess.run(command + ["config", "--format", "json"], cwd=ROOT, capture_output=True, text=True)
    assert result.returncode == 0, result.stderr
    return json.loads(result.stdout)


def rendered(tmp_path, template, **values):
    text = (DEPLOY / "templates" / template).read_text()
    for name, value in values.items():
        text = text.replace(f"__{name}__", value)
    assert "__" not in text, f"unfilled placeholder in {template}"
    target = tmp_path / template
    target.write_text(text)
    return target


def generated_tls_conf(tmp_path, hostname):
    """Runs the command that https.md gives the agent."""
    guide = (DEPLOY / "references/https.md").read_text()
    awk = re.search(r"^ *awk .*?twill-apache/settings/httpd\.conf", guide, re.M | re.S).group(0)
    vhost = subprocess.run(["sh", "-c", awk], cwd=ROOT, capture_output=True, text=True, check=True,
                           env={"PATH": "/usr/bin:/bin", "TWILL_HOST": hostname}).stdout
    return rendered(tmp_path, "tls.conf.head", HOSTNAME=hostname).read_text() + vhost


def test_local_env_template_is_protected_and_complete(tmp_path):
    env = filled_env(tmp_path)
    assert "\nTWILL_PROTECTED_OPERATIONS_SIGN_UP=true\n" in env.read_text()
    assert "__" not in env.read_text()
    services = compose_config(env, "compose.yaml")["services"]
    assert services["twill-apache"]["environment"]["PROTECTED_OPERATIONS_SIGN_UP"] == "true"
    assert services["twill-api"]["environment"]["CM_POSTGRESQL_PASSWORD"] == "0" * 64


def test_server_override_sets_the_public_origin(tmp_path):
    override = rendered(tmp_path, "override.server.yaml", HOSTNAME="twill.example.com")
    apache = compose_config(filled_env(tmp_path), "compose.yaml", override)["services"]["twill-apache"]
    # IPv4 only: the server's own firewall rules don't cover Docker's IPv6 ports.
    assert {(p["host_ip"], str(p["published"])) for p in apache["ports"]} == {("0.0.0.0", "80"), ("0.0.0.0", "443")}
    assert apache["environment"]["MCP_OAUTH_PUBLIC_ORIGIN"] == "https://twill.example.com"


def test_generated_vhost_follows_httpd_conf(tmp_path):
    conf = generated_tls_conf(tmp_path, "twill.example.com")
    assert conf.count("<VirtualHost *:443>") == 1 and "SSLEngine on" in conf
    assert "ProxyPass /api http://twill-api:8801/api timeout=1320" in conf
    assert "Redirect permanent / https://twill.example.com/" in conf


def test_hardening_patch_still_applies():
    patch = DEPLOY / "templates/remove-delete-test-user.patch"
    result = subprocess.run(["git", "apply", "--check", str(patch)], cwd=ROOT, capture_output=True, text=True)
    assert result.returncode == 0, result.stderr


@pytest.mark.parametrize("name", ["twill-deploy", "twill-connect-llm", "twill-first-setup", "twill-connect-apps"])
def test_claude_code_sees_the_same_skill(name):
    link = ROOT / ".claude/skills" / name
    assert link.is_symlink() and link.resolve() == (ROOT / ".agents/skills" / name).resolve()


def test_entry_file_hands_over_to_the_deploy_skill():
    text = (ROOT / "install-instructions-for-llm.md").read_text()
    assert ".agents/skills/twill-deploy/SKILL.md" in text
    assert "git clone" in text and "https://github.com/contextminds/ContextTwill" in text
    assert len(text.splitlines()) < 80


def run_address_filter(tmp_path, allow, chains_exist):
    """Runs the service's script with stand-ins that record what iptables would get."""
    unit = (DEPLOY / "templates/twill-firewall.service").read_text()
    script = re.search(r"^ExecStart=/bin/sh -ec '(.*?)'$", unit, re.M | re.S).group(1).replace("\\\n", "").replace("$$", "$")
    tools = tmp_path / "bin"
    tools.mkdir()
    (tools / "iptables").write_text(f'#!/bin/sh\necho "$*" >> {tmp_path}/calls\n'
                                    f'case "$*" in *"-N "*) exit {1 if chains_exist else 0};; *"-C "*) exit 1;; esac\n')
    (tools / "iptables-restore").write_text(f'#!/bin/sh\necho "restore $*" >> {tmp_path}/calls\ncat > {tmp_path}/restore\n')
    for tool in tools.iterdir():
        tool.chmod(0o755)
    subprocess.run(["sh", "-ec", script], check=True, env={"PATH": f"{tools}:/usr/bin:/bin", "ALLOW": allow})
    return (tmp_path / "calls").read_text().splitlines(), (tmp_path / "restore").read_text().splitlines()


def test_address_filter_replaces_the_list_in_one_step(tmp_path):
    # Emptying the chain first would let everyone in if an address in the list is mistyped.
    calls, restore = run_address_filter(tmp_path, "203.0.113.5 160.79.104.0/21", chains_exist=True)
    assert restore == ["*filter", ":TWILL - [0:0]", "-A TWILL -s 203.0.113.5 -j RETURN",
                       "-A TWILL -s 160.79.104.0/21 -j RETURN", "-A TWILL -j DROP", "COMMIT"]
    assert not any(" -F" in call for call in calls) and calls[-1] == "restore -w --noflush"


def test_address_filter_blocks_everyone_until_the_list_is_loaded(tmp_path):
    calls, _ = run_address_filter(tmp_path, "203.0.113.5", chains_exist=False)
    assert calls.index("-w -A TWILL -j DROP") < min(i for i, call in enumerate(calls) if "-I DOCKER-USER" in call)
    assert "\nBefore=docker.service\n" in (DEPLOY / "templates/twill-firewall.service").read_text()


def test_address_filter_leaves_outgoing_traffic_alone(tmp_path):
    # Without DNAT the rule also drops the containers' own HTTPS requests, for example to the LLM provider.
    calls, _ = run_address_filter(tmp_path, "203.0.113.5", chains_exist=False)
    inserts = [call for call in calls if "-I DOCKER-USER" in call]
    assert len(inserts) == 2 and all("--ctstate DNAT" in call for call in inserts)


def test_skill_zip_fits_the_upload_limits(tmp_path):
    """Runs the ZIP command that twill-connect-apps gives the agent."""
    text = (ROOT / ".agents/skills/twill-connect-apps/SKILL.md").read_text()
    command = re.search(r"```bash\n( *work=.*?)```", text, re.S).group(1).replace("<your copy of ContextTwill>", str(ROOT))
    (tmp_path / "twill-install").mkdir()
    subprocess.run(["sh", "-ec", command], check=True, capture_output=True, env={"PATH": "/usr/bin:/bin", "HOME": str(tmp_path)})
    with zipfile.ZipFile(tmp_path / "twill-install/twill-assistant-tools.zip") as archive:
        assert [n for n in archive.namelist() if not n.endswith("/")] == ["twill-assistant-tools/SKILL.md"]
        _, front, body = archive.read("twill-assistant-tools/SKILL.md").decode().split("---\n", 2)
    original = (ROOT / "skills/twill-assistant-tools/SKILL.md").read_text()
    assert len(yaml.safe_load(front)["description"]) <= 200
    assert body == original.split("---\n", 2)[2]


def test_log_comes_last_in_the_answers_template():
    # Agents append to the end of the file, so whatever section is last receives the log.
    text = (DEPLOY / "templates/answers.md").read_text()
    assert text.rstrip().splitlines()[-1].startswith("- ") and text.index("## Open questions") < text.index("## Log")


def test_commands_that_failed_in_the_real_install_are_gone():
    for path in DEPLOY.rglob("*.md"):
        text = path.read_text()
        assert "nc -vz" not in text, f"{path}: macOS's nc ignores -w for a blocked port and hangs"
        assert "pgrep" not in text, f"{path}: pgrep finds its own command line over SSH"


def test_unanswered_questions_do_not_look_answered():
    text = (DEPLOY / "templates/answers.md").read_text()
    for field in ANSWER_FIELDS:
        if field != "phase":
            assert re.search(rf"^{field}:$", text, re.M), f"{field} has a value before the user answered"


def skill_block(path, start):
    """The first bash block after the given text, as an agent would copy it."""
    text = (ROOT / ".agents/skills" / path).read_text()
    block = re.search(r"^( *)```bash\n(.*?)^ *```", text[text.index(start):], re.M | re.S)
    return "\n".join(line.removeprefix(block.group(1)) for line in block.group(2).splitlines())


def test_litellm_secrets_survive_a_second_run(tmp_path):
    # LiteLLM can't read its own data any more if its salt or database password changes.
    (tmp_path / ".agents").symlink_to(ROOT / ".agents")
    (tmp_path / "data/litellm").mkdir(parents=True)
    (tmp_path / "data/litellm/llm-credentials.env").write_text("OPENAI_API_KEY=test\n")
    block = skill_block("twill-connect-llm/SKILL.md", "**1. Write the files.**")
    results = []
    for _ in range(2):
        subprocess.run(["sh", "-c", block], cwd=tmp_path, check=True, capture_output=True)
        results.append([(tmp_path / "data/litellm" / name).read_text() for name in ("litellm.env", "litellm-db.env")])
    assert "LITELLM_SALT_KEY=sk-" in results[0][0] and results[0] == results[1]


def test_an_update_takes_over_the_pinned_litellm_image(tmp_path):
    (tmp_path / ".agents").symlink_to(ROOT / ".agents")
    current = (LLM / "templates/override.litellm.yaml").read_text()
    override = tmp_path / "compose.override.yaml"
    override.write_text(current.replace(LITELLM_IMAGE, "ghcr.io/berriai/litellm:v1.0.0@sha256:" + "0" * 64))
    assert LITELLM_IMAGE not in override.read_text()
    subprocess.run(["sh", "-c", skill_block("twill-deploy/references/updating.md", "LiteLLM")], cwd=tmp_path, check=True)
    assert override.read_text() == current


def test_interview_does_not_invite_keys_into_the_chat():
    text = (DEPLOY / "references/interview.md").read_text()
    question = re.search(r"^> 4\..*?(?=^> 5\.)", text, re.M | re.S).group(0)
    assert "Don't send me the key here" in question
    assert "never open" in (DEPLOY / "SKILL.md").read_text().lower()


def test_an_update_reports_that_sign_up_was_open(tmp_path):
    # Strangers may have created accounts, so the user has to hear about it. A second run must not change the key.
    (tmp_path / "local.env").write_text("TWILL_API_SECRET=test\n")
    block = skill_block("twill-deploy/references/updating.md", "**Check sign-up protection.**")
    runs = []
    for _ in range(2):
        out = subprocess.run(["sh", "-c", block], cwd=tmp_path, check=True, capture_output=True, text=True).stdout.strip()
        runs.append((out, (tmp_path / "local.env").read_text()))
    assert [out for out, _ in runs] == ["added: sign-up was open", ""]
    assert runs[0][1] == runs[1][1] and runs[0][1].count("_MASTER_KEY=") == 1
