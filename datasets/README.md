# Synthetic job catalogue

`jobs.json` contains 256 synthetic listings across eight role families, seven locations and eight industries. All companies and source URLs are fictional. The seed includes ordinary roles, missing fields, conditional compensation cases and two deliberately constructed duplicate cases. `smoke-labels.json` has two persona label sets and the import classifications. Relevance labels require the corresponding role and skill plus clearly satisfied mandatory conditions. Labels derive from scripted rubric rules over the generator inputs.

Rebuild the checked-in snapshot with `python scripts/generate_catalogue.py --as-of 2026-12-01`. Run with the current date for a fresh demonstration. The scripts use fixed seeds and ISO dates.
