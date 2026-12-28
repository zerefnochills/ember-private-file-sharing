//! Coarse, privacy-preserving in-memory IP rate limiter.
//!
//! Many people can share one address: a shop's Wi-Fi, an office, or a whole mobile network. So
//! the limiter refills continuously, which turns a refusal into a short wait instead of a block
//! for the rest of a window. Each kind of request has its own allowance, and uploads are charged
//! by size, so that many small transfers fit where a few large ones would.
//!
//! Stores short-lived request counters in memory only (never written to disk or logs).
//! IPv6 addresses are truncated to `/64` prefixes to prevent address-rotation abuse.

use std::collections::HashMap;
use std::net::IpAddr;
use std::sync::atomic::{AtomicU32, AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use ember_protocol::DEFAULT_MAX_CIPHERTEXT_BYTES;
use tokio::sync::Mutex;

use crate::error::ServerError;

/// Truncated IP key for coarse rate limiting.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum IpKey {
    V4([u8; 4]),
    V6Prefix([u8; 8]),
}

impl From<IpAddr> for IpKey {
    fn from(ip: IpAddr) -> Self {
        match ip {
            IpAddr::V4(v4) => IpKey::V4(v4.octets()),
            IpAddr::V6(v6) => {
                let octets = v6.octets();
                let mut prefix = [0u8; 8];
                prefix.copy_from_slice(&octets[0..8]);
                IpKey::V6Prefix(prefix)
            }
        }
    }
}

/// What an address is asking for. One kind cannot use up the allowance of another.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Kind {
    Upload,
    Mailbox,
    Report,
    /// Every attempt counts, because this guards the admin token against guessing.
    Admin,
}

/// Allowance per window for everything except uploads.
const OTHER_REQUESTS: u32 = 60;

/// A full-size upload costs this many units.
pub const MAX_UPLOAD_UNITS: u32 = 5;

/// Units an upload costs: 1 for each started fifth of the standard size limit.
///
/// With 300 units, an address can start 60 full-size uploads (what the relay always allowed, so
/// no more disk than before) or 300 small ones.
pub fn upload_units(size: u64) -> u32 {
    let step = DEFAULT_MAX_CIPHERTEXT_BYTES.div_ceil(u64::from(MAX_UPLOAD_UNITS));
    u32::try_from(size.div_ceil(step))
        .unwrap_or(u32::MAX)
        .max(1)
}

/// Rate limit configuration.
#[derive(Clone, Debug)]
pub struct RateLimitConfig {
    /// Units an address can use at once, and get back over one window.
    pub max_requests: u32,
    /// Seconds until a used-up allowance is complete again.
    pub window_secs: u64,
}

impl Default for RateLimitConfig {
    fn default() -> Self {
        Self {
            max_requests: 300,
            window_secs: 900, // 15 minutes
        }
    }
}

/// Thread-safe in-memory rate limiter.
pub struct RateLimiter {
    max_requests: AtomicU32,
    window_secs: AtomicU64,
    /// When the allowance will be complete again, in milliseconds. Nothing else is kept.
    entries: Mutex<HashMap<(Kind, IpKey), u64>>,
}

fn now_millis() -> u64 {
    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .expect("time went backwards");
    u64::try_from(now.as_millis()).unwrap_or(u64::MAX)
}

impl RateLimiter {
    /// Creates a new `RateLimiter` with the given configuration.
    pub fn new(config: RateLimitConfig) -> Self {
        Self {
            max_requests: AtomicU32::new(config.max_requests),
            window_secs: AtomicU64::new(config.window_secs),
            entries: Mutex::new(HashMap::new()),
        }
    }

    /// Sets limit parameters dynamically (useful for test cases).
    pub fn set_limits(&self, max_requests: u32, window_secs: u64) {
        self.max_requests.store(max_requests, Ordering::SeqCst);
        self.window_secs.store(window_secs, Ordering::SeqCst);
    }

    /// Refuses early, without using up anything.
    pub async fn check(&self, kind: Kind, ip: IpAddr, units: u32) -> Result<(), ServerError> {
        self.spend(kind, ip, units, now_millis(), false).await
    }

    /// Uses up part of the allowance, or says how long to wait.
    pub async fn charge(&self, kind: Kind, ip: IpAddr, units: u32) -> Result<(), ServerError> {
        self.spend(kind, ip, units, now_millis(), true).await
    }

    async fn spend(
        &self,
        kind: Kind,
        ip: IpAddr,
        units: u32,
        now: u64,
        keep: bool,
    ) -> Result<(), ServerError> {
        let window = self
            .window_secs
            .load(Ordering::SeqCst)
            .saturating_mul(1_000);
        let mut allowed = self.max_requests.load(Ordering::SeqCst);
        if kind != Kind::Upload {
            allowed = allowed.min(OTHER_REQUESTS);
        }
        let allowed = u64::from(allowed.max(1));
        // Something larger than the whole allowance is possible once it is complete.
        let cost = window.saturating_mul(u64::from(units).min(allowed)) / allowed;

        let mut map = self.entries.lock().await;
        map.retain(|_, complete_at| *complete_at > now);
        let key = (kind, IpKey::from(ip));
        let complete_at = map.get(&key).copied().unwrap_or(now) + cost;
        if complete_at > now + window {
            return Err(ServerError::RateLimited {
                retry_after_secs: (complete_at - now - window).div_ceil(1_000),
            });
        }
        if keep {
            map.insert(key, complete_at);
        }
        Ok(())
    }

    /// Sweeps expired rate limit entries from memory.
    pub async fn sweep_expired(&self) {
        let now = now_millis();
        let mut map = self.entries.lock().await;
        map.retain(|_, complete_at| *complete_at > now);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn limiter(max_requests: u32, window_secs: u64) -> RateLimiter {
        RateLimiter::new(RateLimitConfig {
            max_requests,
            window_secs,
        })
    }

    fn wait(result: Result<(), ServerError>) -> u64 {
        match result.unwrap_err() {
            ServerError::RateLimited { retry_after_secs } => retry_after_secs,
            other => panic!("expected RateLimited, got {other:?}"),
        }
    }

    #[tokio::test]
    async fn allows_up_to_the_limit_and_blocks_only_that_address() {
        let limiter = limiter(3, 60);
        let ip: IpAddr = "192.168.1.100".parse().unwrap();
        for _ in 0..3 {
            limiter.charge(Kind::Upload, ip, 1).await.unwrap();
        }
        assert!((1..=20).contains(&wait(limiter.charge(Kind::Upload, ip, 1).await)));
        let other = "192.168.1.101".parse().unwrap();
        limiter.charge(Kind::Upload, other, 1).await.unwrap();
    }

    #[tokio::test]
    async fn a_busy_shared_address_waits_seconds_and_not_a_whole_window() {
        let limiter = limiter(300, 900);
        let ip: IpAddr = "203.0.113.7".parse().unwrap();
        for _ in 0..300 {
            limiter.spend(Kind::Upload, ip, 1, 0, true).await.unwrap();
        }
        assert_eq!(wait(limiter.spend(Kind::Upload, ip, 1, 0, true).await), 3);
        // The next person gets a place three seconds later, and so on.
        for second in (3..=60).step_by(3) {
            let now = second * 1_000;
            limiter.spend(Kind::Upload, ip, 1, now, true).await.unwrap();
            assert!(limiter.spend(Kind::Upload, ip, 1, now, true).await.is_err());
        }
    }

    #[tokio::test]
    async fn large_uploads_cost_more_so_a_shared_address_cannot_fill_the_disk() {
        let full = DEFAULT_MAX_CIPHERTEXT_BYTES;
        assert_eq!(upload_units(1), 1);
        assert_eq!(upload_units(8 * 1024 * 1024), 1);
        assert_eq!(upload_units(full / 2), 3);
        assert_eq!(upload_units(full), 5);
        let limiter = limiter(300, 900);
        let ip: IpAddr = "203.0.113.7".parse().unwrap();
        for _ in 0..60 {
            let units = upload_units(full);
            limiter
                .spend(Kind::Upload, ip, units, 0, true)
                .await
                .unwrap();
        }
        assert!(limiter.spend(Kind::Upload, ip, 1, 0, true).await.is_err());
    }

    #[tokio::test]
    async fn kinds_do_not_use_up_each_other_and_looking_is_free() {
        let limiter = limiter(300, 900);
        let ip: IpAddr = "203.0.113.7".parse().unwrap();
        for _ in 0..500 {
            limiter.check(Kind::Upload, ip, 5).await.unwrap();
        }
        for _ in 0..60 {
            limiter.spend(Kind::Admin, ip, 1, 0, true).await.unwrap();
        }
        assert!(limiter.spend(Kind::Admin, ip, 1, 0, true).await.is_err());
        limiter.charge(Kind::Report, ip, 1).await.unwrap();
        limiter.charge(Kind::Upload, ip, 1).await.unwrap();
    }

    #[tokio::test]
    async fn an_upload_larger_than_a_tiny_allowance_is_still_possible() {
        let limiter = limiter(2, 60);
        let ip: IpAddr = "203.0.113.7".parse().unwrap();
        limiter.charge(Kind::Upload, ip, 5).await.unwrap();
        assert!(limiter.charge(Kind::Upload, ip, 1).await.is_err());
    }

    #[tokio::test]
    async fn ipv6_addresses_of_one_network_count_together() {
        let limiter = limiter(2, 60);
        let first: IpAddr = "2001:db8:abcd:0012::1".parse().unwrap();
        let second: IpAddr = "2001:db8:abcd:0012:ffff:ffff:ffff:ffff".parse().unwrap();
        limiter.charge(Kind::Upload, first, 1).await.unwrap();
        limiter.charge(Kind::Upload, second, 1).await.unwrap();
        assert!(limiter.charge(Kind::Upload, first, 1).await.is_err());
        let elsewhere = "2001:db8:abcd:0013::1".parse().unwrap();
        limiter.charge(Kind::Upload, elsewhere, 1).await.unwrap();
    }
}
