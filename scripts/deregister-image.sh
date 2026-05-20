#!/usr/bin/env bash

source config.sh

echo "Deleting existing image $(cat image.id)"
aws ec2 deregister-image --delete-associated-snapshots --image-id $(cat image.id)

rm image.id
