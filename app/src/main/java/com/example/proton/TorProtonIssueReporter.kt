package com.example.proton

import uniffi.mail_issue_reporter_service_uniffi.IssueLevel
import uniffi.mail_issue_reporter_service_uniffi.IssueReporter

/**
 * Privacy-preserving local [IssueReporter] that intentionally discards Sentry/telemetry uploads
 * so no third-party observability SDK ever communicates outside Tor.
 */
class TorProtonIssueReporter : IssueReporter {
    override fun report(
        level: IssueLevel,
        userId: String?,
        message: String,
        keys: Map<String, String>
    ) {
        // Intentionally kept local-only; third-party crash/telemetry reporting is disabled.
    }
}
