# Security Policy

## Supported Versions

Luna publishes no releases. Only the current `master` branch is supported: build from it, and check that a problem
still happens there before you report it.

Luna is a client for [Hermes Agent](https://github.com/NousResearch/hermes-agent). If a vulnerability affects Hermes Agent or `hermes dashboard` rather than Luna itself, report it directly to the Hermes Agent project. If it is in code Luna shares with [Kyllene](https://github.com/Giton22/kyllene), the app Luna is based on, consider telling that project too.

## Reporting a Vulnerability

Please report security vulnerabilities privately, through GitHub's private vulnerability reporting where the repository has it turned on:

- [Report a vulnerability on GitHub](https://github.com/SupperTomato/luna/security/advisories/new)

Do not post vulnerability details in public. Luna's repository has issues turned off.

### What to Include

To help reproduce and assess the issue quickly, please include:

- **Affected component**: Android app (`full` or `foss`), Wear OS companion, desktop app, Pebble watchapp, or shared core.
- **Luna version and commit**: the version under **Settings -> About -> App version**, and the commit you built.
- **Environment**: device or OS version, Hermes Agent version, and connection setup (for example, local Wi-Fi, Tailscale, HTTPS, or Cloudflare Access), if relevant.
- **Description and impact**: what the vulnerability is and what an attacker could do with it.
- **Reproduction steps**: clear steps or a minimal proof of concept.
- **Suggested fix or mitigation**, if you have one.

Please omit real passwords, gateway tokens, private gateway addresses, and personal chat contents from your report.

## Response Expectations

Luna is a personal project maintained in spare time, so there is no guaranteed response time. Please keep details
private until a fix is on `master` or a disclosure date is agreed upon.
