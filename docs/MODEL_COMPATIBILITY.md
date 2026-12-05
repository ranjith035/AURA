# Model Compatibility Matrix

| Model | Exact Revision | License | Format | Runtime | Device Tested | Result |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| AURA Built-in Offline | v0.1.0 | Apache-2.0 | Built-in | `LocalHeuristicModelProvider` | JVM / Android | Passing (deterministic MVP) |
| Candidate A (e.g. Gemma / Qwen small) | To be pinned | Verify | `.litertlm` / `.task` | LiteRT-LM | OnePlus 13R | Pending device benchmark |
| Candidate B (GGUF small) | To be pinned | Verify | `.gguf` | llama.cpp (JNI) | OnePlus 13R | Pending device benchmark |
