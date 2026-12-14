// SPDX-FileCopyrightText: 2026 Andrei Kochergin <andrei@oumuamua.dev>
// SPDX-FileCopyrightText: 2026 Oumuamua Labs <info@oumuamua.dev>
// SPDX-License-Identifier: MIT OR Apache-2.0

import Foundation
import Hekate

extension CancelToken: CancellableToken {}

enum RsaProver: HekateProver {
    static func makeCancelToken() -> CancelToken {
        CancelToken()
    }

    static func prove(inputs: RsaInputs, cancel: CancelToken) throws -> Proof {
        try proveRsa(inputs: inputs, cancel: cancel)
    }
}

enum MlDsaProver: HekateProver {
    static func makeCancelToken() -> CancelToken {
        CancelToken()
    }

    static func prove(inputs: MlDsaInputs, cancel: CancelToken) throws -> Proof {
        try proveMldsa(inputs: inputs, cancel: cancel)
    }
}

enum KeccakProver: HekateProver {
    static func makeCancelToken() -> CancelToken {
        CancelToken()
    }

    static func prove(inputs: MessageInputs, cancel: CancelToken) throws -> Proof {
        try proveKeccak(inputs: inputs, cancel: cancel)
    }
}

enum Sha256Prover: HekateProver {
    static func makeCancelToken() -> CancelToken {
        CancelToken()
    }

    static func prove(inputs: MessageInputs, cancel: CancelToken) throws -> Proof {
        try proveSha256(inputs: inputs, cancel: cancel)
    }
}