// SPDX-FileCopyrightText: 2026 Andrei Kochergin <andrei@oumuamua.dev>
// SPDX-FileCopyrightText: 2026 Oumuamua Labs <info@oumuamua.dev>
// SPDX-License-Identifier: MIT OR Apache-2.0

package dev.oumuamua.hekate

/** `request()` called from arbitrary thread
 *  on `Job` cancel. Must be thread-safe and
 *  idempotent. Polled in Rust, not Kotlin. */
public interface CancelToken {
    public fun request()
}