//! Background TTL and inactive upload sweeper for Ember relay server.

use std::time::Duration;
use tokio::time::sleep;

use crate::ending;
use crate::model::EndReason;
use crate::state::{now_secs, AppState};

/// Runs a single sweep iteration across all stored blobs.
pub async fn sweep_once(state: &AppState) -> usize {
    let blobs = match state.storage.list_blobs().await {
        Ok(b) => b,
        Err(_) => return 0,
    };

    let now = now_secs();
    let mut deleted_count = 0;

    for seen in blobs {
        // A record next to its own deletion note was left by an interrupted deletion.
        let half_deleted = state.storage.is_tombstone(&seen.id).await.unwrap_or(false);
        if ending::due(&seen, now, state.upload_timeout_secs).is_none() && !half_deleted {
            continue;
        }
        let held = state.claim_lock.lock().await;
        let ended = match state.storage.get_blob(&seen.id).await {
            Ok(Some(record)) => {
                let reason = ending::due(&record, now, state.upload_timeout_secs);
                let reason = reason.unwrap_or(EndReason::Expired);
                ending::end(state, &held, &record, reason).await.is_ok()
            }
            _ => false,
        };
        if ended {
            deleted_count += 1;
        }
    }

    if let Ok(mailboxes) = state.storage.list_mailboxes().await {
        for mb in mailboxes {
            if now >= mb.expires_at && state.storage.delete_mailbox(&mb.id).await.is_ok() {
                deleted_count += 1;
            }
        }
    }

    if let Ok(reports) = state.storage.list_reports().await {
        for report in reports {
            if now >= report.expires_at && state.storage.delete_report(&report.id).await.is_ok() {
                deleted_count += 1;
            }
        }
    }

    let _ = state.storage.sweep_tombstones(now).await;
    state.pow.sweep_expired().await;
    state.rate_limiter.sweep_expired().await;
    state.access_logger.prune_expired(now);

    deleted_count
}

/// Spawns a background loop that periodically executes `sweep_once`.
pub fn spawn_sweeper(state: AppState, interval: Duration) -> tokio::task::JoinHandle<()> {
    tokio::spawn(async move {
        loop {
            sleep(interval).await;
            sweep_once(&state).await;
        }
    })
}
