# Security Policy

## Reporting a vulnerability

Please do not open a public issue for security problems. Use GitHub's private reporting instead:
[Report a vulnerability](https://github.com/PouryaFA81/TipVoice/security/advisories/new).

Include what you found, steps to reproduce, and the affected version. We aim to acknowledge reports within a few days and to fix confirmed issues in the next release.

## Scope

TipVoice handles microphone audio, server credentials (stored in EncryptedSharedPreferences) and an Accessibility Service that inserts text. Reports about credential leaks, the Accessibility Service reading other screen content, or insecure network handling are especially welcome.

## Supported versions

Only the latest release receives security fixes.
