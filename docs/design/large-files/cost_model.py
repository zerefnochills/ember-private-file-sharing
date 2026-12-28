#!/usr/bin/env python3
"""Monthly cost of relaying transfers, before tax. Change the numbers below and run it again.

Every price was read from the provider's own page or price file on 28 December 2026. Sources are
in ../phase-3a-large-files.md, section 9. Assumptions are marked as such: they are guesses.
"""
from math import ceil

INR = 92.9          # rupees per US dollar, 23 to 25 December 2026
EUR = 99.0 / INR    # dollars per euro, from about 99 rupees per euro in mid-December 2026

DOWNLOADS = 1.1     # assumption: most transfers are opened once, a few are repeated
WAIT_HOURS = 4      # assumption: average time on the relay. The limit is 12
PEAK = 2.5          # assumption: busiest moment compared with the average
UPLOAD_MB = 8       # planned: one stored object for this many encrypted parts
CONTROL = 24.0      # a small server for everything except file content (DigitalOcean, 4 GB)

TRANSFERS = [100, 1_000, 10_000]
SIZES_MB = [50, 250, 500, 1_000]


def tiers(gb, steps):
    cost = 0.0
    for size, price in steps:
        part = min(gb, size)
        cost += part * price
        gb -= part
        if gb <= 0:
            break
    return cost


def load(per_day, mb):
    up = per_day * 30 * mb / 1000                   # GB a month
    down = up * DOWNLOADS
    stored = per_day * mb / 1000 * WAIT_HOURS / 24  # GB on average
    return up, down, stored, stored * PEAK


def one_server_india(per_day, mb, _=None):
    """One server in Bangalore with its own disk: the relay as it is today."""
    up, down, _, peak = load(per_day, mb)
    disk = max(0, peak * 1.3 - 60) * 0.10           # 80 GB comes with the server, 60 usable
    return 24 + disk + max(0, down - 4_000) * 0.01


def spaces_india(per_day, mb, _=None):
    """DigitalOcean Spaces in Bangalore."""
    up, down, stored, _ = load(per_day, mb)
    return CONTROL + 5 + max(0, stored - 250) * 0.02 + max(0, down - 1_024) * 0.01


def r2(per_day, mb, upload_mb=UPLOAD_MB):
    """Cloudflare R2 with a Worker in front. Prices from 1 January 2027."""
    up, down, _, peak = load(per_day, mb)
    puts = up * 1000 / upload_mb
    gets = down * 1000
    storage = max(0, peak - 10) * 0.0185            # billed on each day's peak
    operations = max(0, puts / 1e6 - 1) * 4.50 + max(0, gets / 1e6 - 10) * 0.36
    worker = 5 + max(0, (puts + gets) / 1e6 - 10) * 0.30
    return CONTROL + storage + operations + worker


def b2(per_day, mb, _=None):
    """Backblaze B2. Free downloads are three times what is stored on average, which is little here."""
    up, down, stored, _ = load(per_day, mb)
    return CONTROL + stored / 1000 * 6.95 + max(0, down - 3 * stored) * 0.01


def s3_mumbai(per_day, mb, _=None):
    up, down, stored, _ = load(per_day, mb)
    requests = up * 1000 / UPLOAD_MB * 5e-6 + down * 1000 * 4e-7
    out = tiers(max(0, down - 100), [(10_240, 0.1093), (40_960, 0.085), (102_400, 0.082), (float("inf"), 0.080)])
    return CONTROL + stored * 0.025 + requests + out


def e2e_india(per_day, mb, _=None):
    """E2E Networks, India. Storage is billed on the month's peak, transfer at 3 rupees per GB."""
    up, down, _, peak = load(per_day, mb)
    rupees = 3_422 + 625 + max(0, peak - 250) * 2.5 + down * 3.0
    return rupees / INR


def hetzner_eu(per_day, mb, _=None):
    """Dedicated servers in Germany or Finland, 1 Gbit/s each with unlimited traffic."""
    up, down, _, _ = load(per_day, mb)
    servers = max(1, ceil(down / 110_000))          # assumption: a third of the line can be used
    return servers * (99 + 1.70) * EUR


OPTIONS = {
    "One server, Bangalore (today's relay)": one_server_india,
    "Spaces, Bangalore": spaces_india,
    "R2 with Worker": r2,
    "Backblaze B2": b2,
    "Amazon S3, Mumbai": s3_mumbai,
    "E2E Networks, India": e2e_india,
    "Hetzner dedicated, EU": hetzner_eu,
}


def usd(x):
    return f"${x:,.0f}"


def inr(x):
    n = round(x * INR / 100) * 100
    s = str(n)
    head, tail = s[:-3], s[-3:]
    while len(head) > 2:
        head, tail = head[:-2], head[-2:] + "," + tail
    return "₹" + (head + "," + tail if head else tail)


if __name__ == "__main__":
    print("| Transfers a day | Average size | Out per month | On disk, average | Busiest hour |")
    print("|---|---|---|---|---|")
    for n in TRANSFERS:
        for mb in SIZES_MB:
            up, down, stored, _ = load(n, mb)
            print(f"| {n:,} | {mb if mb < 1000 else '1,000'} MB | {down / 1000:,.1f} TB | {stored:,.0f} GB | {down * 8000 / 30 / 86400 * PEAK:,.0f} Mbit/s |")
    for n in TRANSFERS:
        print(f"\n**{n:,} transfers a day**\n\n| | " + " | ".join(f"{mb if mb < 1000 else '1,000'} MB" for mb in SIZES_MB) + " |")
        print("|---|" + "---|" * len(SIZES_MB))
        for name, cost in OPTIONS.items():
            print(f"| {name} | " + " | ".join(f"{usd(cost(n, mb))}<br>{inr(cost(n, mb))}" for mb in SIZES_MB) + " |")
    print("\nR2 with one object per 1 MB part instead:", ", ".join(f"{n:,} x {mb} MB: {usd(r2(n, mb, 1))}" for n, mb in [(1000, 500), (10000, 500), (10000, 1000)]))
    print("One open link of 2 GB, downloaded 1,000 times: S3", usd(2000 * .1093), "Spaces or B2", usd(2000 * .01), "E2E", inr(2000 * 3 / INR), "R2 about $1")
    for factor in (1.1, 3):
        DOWNLOADS = factor
        print(f"downloads x{factor}: 1,000 x 500 MB:", ", ".join(f"{k.split(',')[0]} {usd(f(1000, 500))}" for k, f in OPTIONS.items()))
