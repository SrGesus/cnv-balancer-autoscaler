#!/usr/bin/env bash

ts=$(date +'%Y%m%d_%H%M%S')

curl -s "http://$(cat instance.dns)/fractals?w=800&h=600&iterations=100" | awk -F',' '{print $2}' | tr -d '" \n\r' | base64 -d > "julia_XS_${ts}.png"

