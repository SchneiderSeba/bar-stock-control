package com.barstock.tenant;

/** Immutable request scope; only the authenticated filter may establish it. */
public final class TenantContext {
    public record Scope(long companyId, String actor, String reason, boolean master, String replyTo, long sessionVersion) {}
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();
    private TenantContext() {}
    public static Scope current() { return CURRENT.get(); }
    static AutoCloseable enter(Scope value) {
        if (CURRENT.get()!=null) throw new IllegalStateException("Nested tenant scope");
        CURRENT.set(value);
        return CURRENT::remove;
    }
}
