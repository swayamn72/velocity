# The live server

The backend runs on one small server, for tests with friends: https://54-253-238-124.sslip.io

One server means that everything stops if it breaks, until someone repairs it. That is fine for a test. Look at it again before a public launch.

## What runs there

| Part | What it does |
|---|---|
| Caddy | Answers the phones over HTTPS, and gets and renews the certificate |
| backend | Our Rust server, from `backend/Dockerfile` |
| db | PostgreSQL with PostGIS. The internet can't reach it |

`backend/deploy/compose.yaml` describes all three.

## Where it is

Amazon EC2 in Sydney (`ap-southeast-2`), because the rules of the AWS account refuse Mumbai. Everything has the tag `project=velocity`:

- a `t3.micro` with 1 GB of memory, 2 GB of swap, Ubuntu 24.04 and a 12 GB encrypted disk
- a fixed address
- a firewall, also named `velocity`: ports 80 and 443 are open to everyone, and 22 (to log in to the server) only to the owner's internet address

It costs about 15 dollars a month. We have no domain yet, so `sslip.io` turns the address into a name, which HTTPS needs.

## Put a new version online

Start Docker Desktop. Then, in Git Bash:

```bash
backend/deploy/update.sh
```

It builds the server on the PC, sends it over, restarts it and checks that it answers. The server itself creates new tables when it starts. Riders are offline for a few seconds.

## Look at it

```bash
ssh -i ~/.ssh/velocity ubuntu@54-253-238-124.sslip.io
cd velocity
docker compose ps                     # is everything running?
docker compose logs --tail 50 backend # what did our server say?
```

If this doesn't connect, your internet address has probably changed. Change the rule for port 22 of the firewall `velocity` in the AWS console, under EC2 in Sydney.

## Secrets

They are only in `velocity/.env` on the server, never in Git. `AUTH_SECRET` and `POSTGRES_PASSWORD` were made there. A new `AUTH_SECRET` logs everyone out. The key to log in to the server is `~/.ssh/velocity` on the owner's PC.

## Before real users

- **Backups.** There are none yet.
- **Our own domain.** The address is part of the app, so changing it needs a new version of the app.
- A closer region, such as Mumbai or Singapore.
