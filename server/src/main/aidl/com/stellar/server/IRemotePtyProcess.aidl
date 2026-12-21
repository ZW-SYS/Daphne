// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
// Copied verbatim (interface + transaction codes) from roro2239/Stellar-API e22b3a0 for wire compatibility.
package com.stellar.server;

interface IRemotePtyProcess {
    ParcelFileDescriptor getPtyFd();
    void resize(long size);
    int waitFor();
    void destroy();
}
