// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
// Copied verbatim (interface + transaction codes) from roro2239/Stellar-API e22b3a0 for wire compatibility.
package com.stellar.server;

interface IUserServiceCallback {
    oneway void onServiceConnected(in IBinder service, String verificationToken) = 1;

    oneway void onServiceDisconnected() = 2;

    oneway void onServiceStartFailed(int errorCode, String message) = 3;
}
