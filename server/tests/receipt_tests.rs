//! What the sender can learn about a drop, and what nobody else can.

use std::sync::Arc;

use axum::body::{to_bytes, Body};
use axum::http::{Request, StatusCode};
use axum::Router;
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use base64::Engine;
use ember_server::model::{BlobRecord, BlobState, ReceiptResponse, ReceiptState};
use ember_server::state::{now_secs, AppState};
use ember_server::storage::fs::FilesystemStorage;
use ember_server::storage::mem::MemoryStorage;
use ember_server::sweeper::sweep_once;
use sha2::{Digest, Sha256};
use tower::ServiceExt;

const ID: &str = "AAAAAAAAAAAAAAAAAAAAAA";
const TOKEN: &str = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB";

fn record(burn: bool, ttl: u64) -> BlobRecord {
    let now = now_secs();
    BlobRecord {
        id: ID.into(),
        delete_token_hash: Sha256::digest(TOKEN.as_bytes()).into(),
        size: 3,
        parts: 1,
        burn,
        created_at: now - 10,
        expires_at: now + ttl,
        state: BlobState::Available,
        claim_token_hash: None,
        claim_expires_at: None,
    }
}

async fn relay(record: &BlobRecord) -> (AppState, Router) {
    let mut state = AppState::new(Arc::new(MemoryStorage::new()));
    state.admin_token = Some("admin-token-for-tests".into());
    state.storage.create_blob(record).await.unwrap();
    state.storage.write_part(ID, 0, b"abc").await.unwrap();
    (state.clone(), ember_server::app(state))
}

async fn call(app: &Router, method: &str, path: &str, auth: Option<&str>) -> (StatusCode, Vec<u8>) {
    let mut request = Request::builder().method(method).uri(path);
    if let Some(value) = auth {
        request = request.header("Authorization", format!("Bearer {value}"));
    }
    let response = app
        .clone()
        .oneshot(request.body(Body::empty()).unwrap())
        .await
        .unwrap();
    let status = response.status();
    let body = to_bytes(response.into_body(), 1 << 20).await.unwrap();
    (status, body.to_vec())
}

async fn receipt(app: &Router) -> ReceiptResponse {
    let (status, body) = call(app, "GET", &format!("/v1/blobs/{ID}/receipt"), Some(TOKEN)).await;
    assert_eq!(status, StatusCode::OK);
    serde_json::from_slice(&body).unwrap()
}

async fn claim(app: &Router) -> String {
    let (status, body) = call(app, "POST", &format!("/v1/blobs/{ID}/claim"), None).await;
    assert_eq!(status, StatusCode::OK);
    let json: serde_json::Value = serde_json::from_slice(&body).unwrap();
    json["claim"].as_str().unwrap().to_string()
}

#[tokio::test]
async fn opening_is_only_reported_after_the_recipient_confirms_it() {
    let (_, app) = relay(&record(true, 3600)).await;
    assert_eq!(receipt(&app).await.state, ReceiptState::Available);

    let token = claim(&app).await;
    let started = receipt(&app).await;
    assert_eq!(started.state, ReceiptState::Claimed);
    assert_eq!(started.ended_at, None);

    let request = Request::builder()
        .method("POST")
        .uri(format!("/v1/blobs/{ID}/finish"))
        .header("X-Claim", token)
        .body(Body::empty())
        .unwrap();
    assert!(app
        .clone()
        .oneshot(request)
        .await
        .unwrap()
        .status()
        .is_success());
    let done = receipt(&app).await;
    assert_eq!(done.state, ReceiptState::RecipientFinished);
    assert!(done.ended_at.is_some());
}

#[tokio::test]
async fn an_abandoned_opening_is_not_reported_as_opened() {
    let (mut state, _) = relay(&record(true, 3600)).await;
    state.claim_window_secs = 0;
    let app = ember_server::app(state);
    claim(&app).await;
    assert_eq!(receipt(&app).await.state, ReceiptState::ClaimLapsed);
}

#[tokio::test]
async fn expiry_revocation_and_removal_stay_distinct() {
    let mut expired = record(false, 3600);
    expired.expires_at = now_secs() - 1;
    let (state, app) = relay(&expired).await;
    sweep_once(&state).await;
    assert_eq!(receipt(&app).await.state, ReceiptState::Expired);

    let (_, app) = relay(&record(false, 3600)).await;
    let (status, _) = call(&app, "DELETE", &format!("/v1/blobs/{ID}"), Some(TOKEN)).await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    assert_eq!(receipt(&app).await.state, ReceiptState::Revoked);

    let (_, app) = relay(&record(false, 3600)).await;
    let body = serde_json::json!({
        "target_id": ID, "target_type": "blob", "request_ref": "r-1",
        "operator": "op", "reason": "order",
    });
    let request = Request::builder()
        .method("POST")
        .uri("/v1/admin/takedown")
        .header("Authorization", "Bearer admin-token-for-tests")
        .header("Content-Type", "application/json")
        .body(Body::from(body.to_string()))
        .unwrap();
    assert_eq!(
        app.clone().oneshot(request).await.unwrap().status(),
        StatusCode::OK
    );
    assert_eq!(receipt(&app).await.state, ReceiptState::Removed);
}

#[tokio::test]
async fn only_the_sender_can_read_a_receipt() {
    let (_, app) = relay(&record(false, 3600)).await;
    let path = format!("/v1/blobs/{ID}/receipt");
    let wrong = URL_SAFE_NO_PAD.encode([7u8; 32]);
    let check = |auth: Option<String>| {
        let (app, path) = (app.clone(), path.clone());
        async move { call(&app, "GET", &path, auth.as_deref()).await.0 }
    };
    assert_eq!(check(None).await, StatusCode::UNAUTHORIZED);
    assert_eq!(check(Some(wrong.clone())).await, StatusCode::UNAUTHORIZED);

    call(&app, "DELETE", &format!("/v1/blobs/{ID}"), Some(TOKEN)).await;
    assert_eq!(check(Some(wrong)).await, StatusCode::UNAUTHORIZED);
    // A link holder still learns only that the drop is gone.
    let (status, body) = call(&app, "GET", &format!("/v1/blobs/{ID}"), None).await;
    assert_eq!(status, StatusCode::GONE);
    assert!(!String::from_utf8_lossy(&body).contains("revoked"));
}

#[tokio::test]
async fn deletion_records_survive_on_disk_and_are_swept() {
    let dir = tempfile::tempdir().unwrap();
    let storage = FilesystemStorage::new(dir.path()).await.unwrap();
    let state = AppState::new(Arc::new(storage));
    let app = ember_server::app(state.clone());
    state
        .storage
        .create_blob(&record(false, 3600))
        .await
        .unwrap();
    call(&app, "DELETE", &format!("/v1/blobs/{ID}"), Some(TOKEN)).await;
    assert_eq!(receipt(&app).await.state, ReceiptState::Revoked);

    // A record written by an older relay holds only a time. The reason is unknown, not guessed.
    let file = dir.path().join(".tombstones").join(ID);
    std::fs::write(&file, (now_secs() + 60).to_string()).unwrap();
    let path = format!("/v1/blobs/{ID}/receipt");
    assert_eq!(
        call(&app, "GET", &path, Some(TOKEN)).await.0,
        StatusCode::GONE
    );

    std::fs::write(&file, "1").unwrap();
    sweep_once(&state).await;
    assert!(
        !file.exists(),
        "deletion records must not be kept past their time"
    );
}
