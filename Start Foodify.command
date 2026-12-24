#!/bin/zsh
set -e
cd "${0:A:h}"
echo "Keep this window open while using Foodify. Press Control-C to stop."
python3 server/api.py
