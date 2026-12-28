# Third-Party Notices

PodBridge bundles the following third-party library:

## AndroidHiddenApiBypass (org.lsposed.hiddenapibypass:hiddenapibypass:6.2)

Copyright 2021-2025 LSPosed

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

Source: https://github.com/LSPosed/AndroidHiddenApiBypass
Used only to exempt the Bluetooth classes (`BluetoothSocket`,
`BluetoothDevice`, `BluetoothAdapter`, `BluetoothA2dp`, `BluetoothHeadset`)
from non-SDK interface restrictions so a secure classic (BR/EDR) L2CAP channel
can be opened to AirPods and audio profiles can be requested after in-app pairing.
