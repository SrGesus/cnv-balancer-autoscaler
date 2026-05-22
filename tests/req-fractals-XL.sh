#!/usr/bin/env bash

ts=$(date +'%Y%m%d_%H%M%S')

curl -s "http://$(cat instance.dns)/fractals?w=7500&h=6000&iterations=1000000" | awk -F',' '{print $2}' | tr -d '" \n\r' | base64 -d > "julia_XL_${ts}.png"
