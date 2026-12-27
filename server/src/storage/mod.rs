//! Storage trait and backends for Ember relay server.

pub mod fs;
pub mod mem;

use crate::error::ServerError;
use crate::model::{
    BlobRecord, MailboxMessageRecord, MailboxRecord, ReportRecord, TakedownRecord, Tombstone,
    TransparencyStats,
};
use async_trait::async_trait;

/// Abstract storage interface for blob records and opaque ciphertext parts.
#[async_trait]
pub trait Storage: Send + Sync + 'static {
    /// Inserts a new blob metadata record.
    async fn create_blob(&self, record: &BlobRecord) -> Result<(), ServerError>;

    /// Retrieves a blob metadata record by ID.
    async fn get_blob(&self, id: &str) -> Result<Option<BlobRecord>, ServerError>;

    /// Updates an existing blob metadata record.
    async fn update_blob(&self, record: &BlobRecord) -> Result<(), ServerError>;

    /// Completely removes a blob and all of its uploaded parts.
    async fn delete_blob(&self, id: &str) -> Result<(), ServerError>;

    /// Writes raw ciphertext bytes for part `part_index`.
    async fn write_part(&self, id: &str, part_index: u32, data: &[u8]) -> Result<(), ServerError>;

    /// Reads raw ciphertext bytes for part `part_index`.
    async fn read_part(&self, id: &str, part_index: u32) -> Result<Option<Vec<u8>>, ServerError>;

    /// Checks if part `part_index` has been uploaded.
    async fn part_exists(&self, id: &str, part_index: u32) -> Result<bool, ServerError>;

    /// Gets the size in bytes of an uploaded part.
    async fn get_part_size(&self, id: &str, part_index: u32) -> Result<Option<u64>, ServerError>;

    /// Lists all active blob records (for sweeper).
    async fn list_blobs(&self) -> Result<Vec<BlobRecord>, ServerError>;

    /// Records an expired or burned blob ID as a tombstone so subsequent requests return 410 Gone.
    async fn record_tombstone(&self, id: &str, tombstone: &Tombstone) -> Result<(), ServerError>;

    /// Returns what is known about a deleted blob.
    async fn get_tombstone(&self, id: &str) -> Result<Option<Tombstone>, ServerError>;

    /// Checks if a blob ID is a tombstone (burned or expired).
    async fn is_tombstone(&self, id: &str) -> Result<bool, ServerError>;

    /// Cleans up tombstones that have passed their retention period.
    async fn sweep_tombstones(&self, now: u64) -> Result<usize, ServerError>;

    /// Inserts a new mailbox record.
    async fn create_mailbox(&self, record: &MailboxRecord) -> Result<(), ServerError>;

    /// Retrieves a mailbox record by ID.
    async fn get_mailbox(&self, id: &str) -> Result<Option<MailboxRecord>, ServerError>;

    /// Deletes a mailbox and all of its queued messages.
    async fn delete_mailbox(&self, id: &str) -> Result<(), ServerError>;

    /// Appends a message payload to a mailbox queue, returning the assigned message ID.
    async fn push_mailbox_message(
        &self,
        id: &str,
        payload: Vec<u8>,
        now: u64,
    ) -> Result<u64, ServerError>;

    /// Retrieves messages from a mailbox queue.
    async fn get_mailbox_messages(
        &self,
        id: &str,
        after_id: Option<u64>,
        drain: bool,
    ) -> Result<Vec<MailboxMessageRecord>, ServerError>;

    /// Lists all active mailboxes (for sweeper).
    async fn list_mailboxes(&self) -> Result<Vec<MailboxRecord>, ServerError>;

    /// Records an entry into the append-only takedown log.
    async fn record_takedown(&self, record: TakedownRecord) -> Result<(), ServerError>;

    /// Lists all takedown records from the log.
    async fn list_takedowns(&self) -> Result<Vec<TakedownRecord>, ServerError>;

    /// Saves a user abuse report.
    async fn save_report(&self, report: ReportRecord) -> Result<(), ServerError>;

    /// Lists active user reports.
    async fn list_reports(&self) -> Result<Vec<ReportRecord>, ServerError>;

    /// Deletes a report record (e.g. on resolution or expiry).
    async fn delete_report(&self, id: &str) -> Result<(), ServerError>;

    /// Computes aggregate transparency statistics (counts only).
    async fn get_transparency_stats(&self) -> Result<TransparencyStats, ServerError>;
}
