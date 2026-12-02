# Measurements

Local fixture measurements. Not a phone dump.

## Token method

name: chars-div-4
label: estimate
formula: ceil(character length of the filtered projection / 4)
api: none

## Ref scheme

Primary key fields are window id, resource id, class name, and normalized text. Bounds and ancestor path are tie-break only. vendor_hash: not used

grammar_change: none

These fixture token counts are not the mainstream-app bar and are not evidence about mainstream apps. A missing Pixel or Samsung is a gap, not a grammar change, and a device gap is not a reason to change FSB's grammar.

unmodified FSB pass not run

| framework | tokens | token_method | token_label | fidelity | latency | ref_stability | device_gap |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Views | 47 | chars-div-4 | estimate | resource-ids-present | fixture-local:0 | n/a-single-snapshot | n/a-fixture |
