# Alpha 3 — Native reader adapter header

Device log: Alpha 2 hooks installed and Reader resumed; no Phrase bind/state events. Static inspection of classes3.dex in the original 3.6 bundle (SHA-256 pinned by module) identified a prior row-creation gate:
- v3c.getItemCount code 0x3a593c, v3c.getItemViewType 0x3a5984: call jmb.transient with v3c.tailrec, allocate header type 0 only for single words.
- xm.getItemCount 0x1c3c4c and getItemViewType 0x1c3ca0: equivalent check using xm.native (o75).transient.
- pl constructor 0x1bf2e4 caches jmb result in boolean field this. Count, type and content indexing use that field.
- dlc.inline(nxa), operator(), super(int,ml9) construct the three adapters. Register phrase adapters from these factories only while ReaderActivity is resumed.
- onBindViewHolder type 0 uses n75.transient(o75). n75.return is the native n86 repository; gb3 is constructed with o75.record and n75.class.throw(). The native v81 click listener is installed regardless of eligibility. Reuse state and click listener; do not override null state.
- No changes to tokenizer, highlighting, statistics, dictionary or bulk-add. No selected text in logs.
- Device behavior and adapter factory reachability still unverified. If no adapter diagnostics, investigate other provider paths.
