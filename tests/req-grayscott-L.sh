#!/usr/bin/env bash

ts=$(date +'%Y%m%d_%H%M%S')

curl -s "http://$(cat instance.dns)/grayscott?size=256&maxIterations=2500&f=0.030&k=0.062&stopOnExtinction=false&seedMode=stripe" | awk -F',' '{print $2}' | tr -d '" \n\r' | base64 -d > "grayscott_L_${ts}.png"

