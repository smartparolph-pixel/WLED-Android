# Demo lantern

Files served by Sinag's Demo Mode (`service/demo/`) so app reviewers can try every screen without a
SmartParol lantern.

- `index.htm`, `index.css`, `index.js`, `iro.js`, `rangetouch.js`: WLED's own control page, unmodified, from
  [WLED v0.15.3](https://github.com/wled/WLED/tree/v0.15.3/wled00/data) (the firmware Parol lanterns run).
  Licensed under the EUPL 1.2: see `LICENSE-WLED.txt`.
- `effects.json`: effect names, effect slider data and palette names of WLED v0.15.3, extracted from
  `wled00/FX.cpp` and `wled00/FX_fcn.cpp`. Served as `/json/eff`, `/json/fxdata` and `/json/pal`.

When the approved firmware changes (`ApprovedFirmware`), refresh these files from the same release tag.
