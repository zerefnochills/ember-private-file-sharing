//! A drop ends once, for one reason. Cancelling, opening, expiry and removal can arrive in the
//! same instant, and whoever comes second must be told that it was too late.

use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use axum::body::{to_bytes, Body};
use axum::http::{Request, StatusCode};
use axum::Router;
use ember_server::model::{
    BlobRecord, BlobState, MailboxMessageRecord, MailboxRecord, ReceiptResponse, ReceiptState,
    ReportRecord, TakedownRecord, Tombstone, TransparencyStats,
};
use ember_server::state::{now_secs, AppState};
use ember_server::storage::mem::MemoryStorage;
use ember_server::storage::Storage;
use ember_server::sweeper::sweep_once;
use ember_server::ServerError;
use sha2::{Digest, Sha256};
use tower::ServiceExt;

const TOKEN: &str = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB";

/// Memory storage that takes as long as a disk, so that requests really overlap.
struct SlowStorage(MemoryStorage);

async fn disk() {
    tokio::time::sleep(Duration::from_millis(1)).await;
}

macro_rules! forward {
    ($($(#[$slow:ident])? fn $name:ident($($arg:ident: $ty:ty),*) -> $out:ty;)*) => {
        #[async_trait]
        impl Storage for SlowStorage {
            $(async fn $name(&self, $($arg: $ty),*) -> Result<$out, ServerError> {
                $(let _ = stringify!($slow); disk().await;)?
                let result = self.0.$name($($arg),*).await;
                $(let _ = stringify!($slow); disk().await;)?
                result
            })*
        }
    };
}

forward! {
    fn create_blob(record: &BlobRecord) -> ();
    #[slow] fn get_blob(id: &str) -> Option<BlobRecord>;
    #[slow] fn update_blob(record: &BlobRecord) -> ();
    #[slow] fn delete_blob(id: &str) -> ();
    fn write_part(id: &str, part_index: u32, data: &[u8]) -> ();
    fn read_part(id: &str, part_index: u32) -> Option<Vec<u8>>;
    fn part_exists(id: &str, part_index: u32) -> bool;
    fn get_part_size(id: &str, part_index: u32) -> Option<u64>;
    fn list_blobs() -> Vec<BlobRecord>;
    #[slow] fn record_tombstone(id: &str, tombstone: &Tombstone) -> ();
    fn get_tombstone(id: &str) -> Option<Tombstone>;
    fn is_tombstone(id: &str) -> bool;
    fn sweep_tombstones(now: u64) -> usize;
    fn create_mailbox(record: &MailboxRecord) -> ();
    fn get_mailbox(id: &str) -> Option<MailboxRecord>;
    fn delete_mailbox(id: &str) -> ();
    fn push_mailbox_message(id: &str, payload: Vec<u8>, now: u64) -> u64;
    fn get_mailbox_messages(id: &str, after_id: Option<u64>, drain: bool) -> Vec<MailboxMessageRecord>;
    fn list_mailboxes() -> Vec<MailboxRecord>;
    fn record_takedown(record: TakedownRecord) -> ();
    fn list_takedowns() -> Vec<TakedownRecord>;
    fn save_report(report: ReportRecord) -> ();
    fn list_reports() -> Vec<ReportRecord>;
    fn delete_report(id: &str) -> ();
    fn get_transparency_stats() -> TransparencyStats;
}

struct Relay {
    state: AppState,
    app: Router,
    id: String,
}

impl Relay {
    async fn new() -> Self {
        let mut state = AppState::new(Arc::new(SlowStorage(MemoryStorage::new())));
        state.admin_token = Some("admin-token-for-tests".into());
        state.rate_limiter.set_limits(100_000, 900);
        let id = ember_core::generate_blob_id();
        let now = now_secs();
        let record = BlobRecord {
            id: id.clone(),
            delete_token_hash: Sha256::digest(TOKEN.as_bytes()).into(),
            size: 3,
            parts: 1,
            burn: true,
            created_at: now - 10,
            expires_at: now + 3600,
            state: BlobState::Available,
            claim_token_hash: None,
            claim_expires_at: None,
        };
        state.storage.create_blob(&record).await.unwrap();
        state.storage.write_part(&id, 0, b"abc").await.unwrap();
        let app = ember_server::app(state.clone());
        Self { state, app, id }
    }

    async fn call(
        &self,
        method: &str,
        action: &str,
        header: (&str, &str),
    ) -> (StatusCode, Vec<u8>) {
        let request = Request::builder()
            .method(method)
            .uri(format!("/v1/blobs/{}{action}", self.id))
            .header(header.0, header.1)
            .body(Body::empty())
            .unwrap();
        let response = self.app.clone().oneshot(request).await.unwrap();
        let status = response.status();
        let body = to_bytes(response.into_body(), 1 << 20).await.unwrap();
        (status, body.to_vec())
    }

    async fn claim(&self) -> String {
        let (status, body) = self.call("POST", "/claim", ("X-None", "")).await;
        assert_eq!(status, StatusCode::OK);
        let json: serde_json::Value = serde_json::from_slice(&body).unwrap();
        json["claim"].as_str().unwrap().to_string()
    }

    async fn cancel(&self) -> StatusCode {
        let auth = format!("Bearer {TOKEN}");
        self.call("DELETE", "", ("Authorization", &auth)).await.0
    }

    async fn finish(&self, claim: &str) -> StatusCode {
        self.call("POST", "/finish", ("X-Claim", claim)).await.0
    }

    async fn remove(&self) -> StatusCode {
        let body = serde_json::json!({
            "target_id": self.id, "target_type": "blob", "request_ref": "r-1",
            "operator": "op", "reason": "order",
        });
        let request = Request::builder()
            .method("POST")
            .uri("/v1/admin/takedown")
            .header("Authorization", "Bearer admin-token-for-tests")
            .header("Content-Type", "application/json")
            .body(Body::from(body.to_string()))
            .unwrap();
        self.app.clone().oneshot(request).await.unwrap().status()
    }

    async fn receipt(&self) -> ReceiptResponse {
        let auth = format!("Bearer {TOKEN}");
        let (status, body) = self.call("GET", "/receipt", ("Authorization", &auth)).await;
        assert_eq!(status, StatusCode::OK);
        serde_json::from_slice(&body).unwrap()
    }
}

/// Lets the second request start a little later each round, to try every order.
async fn after(round: u64) {
    tokio::time::sleep(Duration::from_micros(round * 400)).await;
}

#[tokio::test]
async fn cancelling_and_opening_in_the_same_instant_give_one_answer() {
    let (mut cancelled, mut opened) = (0, 0);
    for round in 0..24 {
        for cancel_first in [true, false] {
            let relay = Relay::new().await;
            let claim = relay.claim().await;
            let (cancel, finish) = tokio::join!(
                async {
                    after(if cancel_first { 0 } else { round }).await;
                    relay.cancel().await
                },
                async {
                    after(if cancel_first { round } else { 0 }).await;
                    relay.finish(&claim).await
                }
            );
            let told = relay.receipt().await.state;
            match (cancel, finish) {
                (StatusCode::NO_CONTENT, StatusCode::GONE) => {
                    assert_eq!(told, ReceiptState::Revoked);
                    cancelled += 1;
                }
                (StatusCode::GONE, StatusCode::OK) => {
                    assert_eq!(told, ReceiptState::RecipientFinished);
                    opened += 1;
                }
                other => panic!("both sides were told that they succeeded: {other:?}, {told:?}"),
            }
        }
    }
    assert!(cancelled > 0 && opened > 0, "both orders were tried");
}

#[tokio::test]
async fn nothing_replaces_the_reason_a_drop_ended() {
    for round in 0..12 {
        let relay = Relay::new().await;
        let claim = relay.claim().await;
        let (finish, _, _) = tokio::join!(
            relay.finish(&claim),
            async {
                after(round).await;
                relay.remove().await
            },
            async {
                after(round / 2).await;
                sweep_once(&relay.state).await
            }
        );
        let told = relay.receipt().await.state;
        if finish == StatusCode::OK {
            assert_eq!(told, ReceiptState::RecipientFinished, "round {round}");
        } else {
            assert_eq!(told, ReceiptState::Removed, "round {round}");
        }
        relay.remove().await;
        assert_eq!(relay.receipt().await.state, told, "a later removal");
    }
}

#[tokio::test]
async fn a_cancelled_opening_is_admitted_to_the_sender_only() {
    let relay = Relay::new().await;
    assert_eq!(relay.cancel().await, StatusCode::NO_CONTENT);
    assert!(!relay.receipt().await.opening_started);

    let relay = Relay::new().await;
    let claim = relay.claim().await;
    assert_eq!(relay.cancel().await, StatusCode::NO_CONTENT);
    let told = relay.receipt().await;
    assert_eq!(told.state, ReceiptState::Revoked);
    assert!(told.opening_started, "they may have part or all of it");
    // The recipient gets nothing more, and cannot turn the cancellation into an opening.
    let (part, _) = relay.call("GET", "/parts/0", ("X-Claim", &claim)).await;
    assert_eq!(part, StatusCode::GONE);
    assert_eq!(relay.finish(&claim).await, StatusCode::GONE);
    assert_eq!(relay.receipt().await.state, ReceiptState::Revoked);

    let relay = Relay::new().await;
    let claim = relay.claim().await;
    assert_eq!(relay.finish(&claim).await, StatusCode::OK);
    assert_eq!(relay.cancel().await, StatusCode::GONE, "too late");
    let (_, body) = relay.call("GET", "", ("X-None", "")).await;
    assert!(!String::from_utf8_lossy(&body).contains("opening"));
}

/// A repeated "upload complete" used to write an old record back, which forgot the claim.
#[tokio::test]
async fn repeating_the_end_of_an_upload_does_not_allow_a_second_opening() {
    for round in 0..12 {
        let relay = Relay::new().await;
        let mut record = relay
            .state
            .storage
            .get_blob(&relay.id)
            .await
            .unwrap()
            .unwrap();
        record.state = BlobState::Uploading;
        relay.state.storage.update_blob(&record).await.unwrap();
        let auth = format!("Bearer {TOKEN}");
        let complete = || relay.call("POST", "/complete", ("Authorization", &auth));
        let (_, _, claimed) = tokio::join!(
            complete(),
            async {
                after(round).await;
                complete().await
            },
            async {
                loop {
                    let (status, _) = relay.call("POST", "/claim", ("X-None", "")).await;
                    if status == StatusCode::OK {
                        return 1;
                    }
                }
            }
        );
        let (second, _) = relay.call("POST", "/claim", ("X-None", "")).await;
        assert_eq!(
            (claimed, second),
            (1, StatusCode::CONFLICT),
            "round {round}"
        );
    }
}

#[tokio::test]
async fn an_interrupted_deletion_is_finished_and_keeps_its_reason() {
    let relay = Relay::new().await;
    let record = relay
        .state
        .storage
        .get_blob(&relay.id)
        .await
        .unwrap()
        .unwrap();
    let note = Tombstone::new(
        &record,
        ember_server::model::EndReason::RecipientFinished,
        now_secs(),
    );
    relay
        .state
        .storage
        .record_tombstone(&relay.id, &note)
        .await
        .unwrap();
    sweep_once(&relay.state).await;
    assert!(relay
        .state
        .storage
        .get_blob(&relay.id)
        .await
        .unwrap()
        .is_none());
    assert_eq!(relay.receipt().await.state, ReceiptState::RecipientFinished);
}
