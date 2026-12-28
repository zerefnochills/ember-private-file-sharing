//! The only place where a drop ends.
//!
//! Cancelling, opening, expiry, a lapsed opening and removal by the operator can arrive in the
//! same instant. All of them go through here while holding `claim_lock`. The first reason is
//! written down and never replaced, so a sender is not told "cancelled" about a drop that was
//! already reported as opened.

use tokio::sync::MutexGuard;

use crate::error::ServerError;
use crate::model::{BlobRecord, BlobState, EndReason, Tombstone};
use crate::state::{now_secs, AppState};

/// Proof that the caller holds `claim_lock`.
pub type Held<'a> = MutexGuard<'a, ()>;

/// Why this drop has to end by itself now, if it has to.
pub fn due(record: &BlobRecord, now: u64, upload_timeout_secs: u64) -> Option<EndReason> {
    let lapsed = record.burn && record.claim_expires_at.is_some_and(|exp| now >= exp);
    let abandoned =
        record.state == BlobState::Uploading && now >= record.created_at + upload_timeout_secs;
    if now >= record.expires_at || abandoned {
        Some(EndReason::Expired)
    } else if lapsed {
        Some(EndReason::ClaimLapsed)
    } else {
        None
    }
}

/// Ends a drop. The reason is written before the content goes, and only if there is none yet.
pub async fn end(
    state: &AppState,
    _held: &Held<'_>,
    record: &BlobRecord,
    reason: EndReason,
) -> Result<(), ServerError> {
    let known = state.storage.get_tombstone(&record.id).await?;
    if known.and_then(|tombstone| tombstone.reason).is_none() {
        let tombstone = Tombstone::new(record, reason, now_secs());
        state
            .storage
            .record_tombstone(&record.id, &tombstone)
            .await?;
    }
    state.storage.delete_blob(&record.id).await
}

/// Reads a drop, and ends it first when its time is over.
pub async fn lookup_held(
    state: &AppState,
    held: &Held<'_>,
    id: &str,
) -> Result<BlobRecord, ServerError> {
    let Some(record) = state.storage.get_blob(id).await? else {
        return Err(if state.storage.is_tombstone(id).await? {
            ServerError::Gone
        } else {
            ServerError::NotFound
        });
    };
    match due(&record, now_secs(), state.upload_timeout_secs) {
        Some(reason) => {
            end(state, held, &record, reason).await?;
            Err(ServerError::Gone)
        }
        None => Ok(record),
    }
}

/// The same for callers that only read. Takes the lock only when something has to change.
pub async fn lookup(state: &AppState, id: &str) -> Result<BlobRecord, ServerError> {
    if let Some(record) = state.storage.get_blob(id).await? {
        if due(&record, now_secs(), state.upload_timeout_secs).is_none() {
            return Ok(record);
        }
    }
    let held = state.claim_lock.lock().await;
    lookup_held(state, &held, id).await
}
