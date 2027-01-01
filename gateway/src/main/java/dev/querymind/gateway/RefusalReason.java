package dev.querymind.gateway;

/** Why the gateway said no. The code is written to the audit log and returned to the caller. */
public enum RefusalReason {
    /** The SQL can't be read, or isn't exactly one SELECT. */
    NOT_A_SINGLE_SELECT,
    /** A table, column or function doesn't exist, or this role may not use it. We never say which. */
    NOT_ALLOWED_OR_UNKNOWN,
    /** Valid SQL that uses a feature the gateway doesn't support. */
    UNSUPPORTED_SQL,
    /** This company, role or data source combination has no access at all. */
    NO_ACCESS
}
