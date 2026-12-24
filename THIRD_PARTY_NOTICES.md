# Third-party notes
The projects in [source review](docs/research/repositories.md) are references only. No reuse. Maven wrapper scripts from Apache Maven Wrapper (Apache 2.0). Eclipse Temurin (GPLv2 with Classpath Exception), PostgreSQL (PostgreSQL License) and Zonky binary packaging (Apache 2.0) are local tooling, excluded from Git. Spring Boot and Maven use Apache 2.0. See published dependency metadata for transitive terms. No license is granted here for third-party brands.

Web runtime includes React and TanStack Query (MIT), Lucide (ISC, with upstream Feather terms where applicable) and Manrope (SIL OFL 1.1 via Fontsource). Vite and Vitest are MIT, TypeScript and Playwright Apache 2.0. Exact packages and registry integrity hashes are in package-lock.json. Keep each package's bundled license with redistributed assets. The RELAY mark, mountain pass, cable car and merchant signs are original SVG artwork. No source video or reference photography is distributed.

The Android build uses the generated Gradle 8.11.1 wrapper, Kotlin, AndroidX, Compose and Material 3 (Apache 2.0). JUnit 4.13.2 is a test-only dependency (EPL 1.0). Android SDK tools are locally licensed and excluded from version control.

The browser overview uses Three.js 0.188.0 (MIT). Its card geometry, engravings, shaders, illustrative wallet and fictional demo notes were created for RELAY. The spring pool, branches and blossom backgrounds were generated for this project with OpenAI ImageGen and encoded as WebP. The user-supplied motion references are excluded.

## Three.js

The MIT License

Copyright © 2010-2026 three.js authors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.

## Razorpay Checkout

The optional Android checkout module resolves Razorpay Checkout 1.6.41 from Maven Central. Its POM identifies the SDK as proprietary. The browser requests Razorpay Standard Checkout from the provider only when opening a test payment. Provider terms apply. No SDK binaries, provider keys or merchant records are redistributed here.

## QR readers and test fixtures

The browser uses [jsQR](https://github.com/cozmo/jsQR) (Apache 2.0). Browser tests generate fictional QR inputs with [node-qrcode](https://github.com/soldair/node-qrcode) (MIT). Android uses [ZXing](https://github.com/zxing/zxing) and [ZXing Android Embedded](https://github.com/journeyapps/zxing-android-embedded) (Apache 2.0). AndroidX Room provides local persistence. Their respective licenses and notices apply.

## Android certificate evidence

The backend uses Bouncy Castle Java 1.87 for ASN.1 parsing and test-only certificate generation. See the [Bouncy Castle license](https://www.bouncycastle.org/licence.html). No attestation roots, private keys or revocation lists are distributed with this repository.
