#!/usr/bin/env bash

source config.sh

# Create IAM role for Lambda function.
aws iam create-role \
        --role-name lambda-role \
        --assume-role-policy-document '{"Version": "2012-10-17","Statement": [{ "Effect": "Allow", "Principal": {"Service": "lambda.amazonaws.com"}, "Action": "sts:AssumeRole"}]}'


# Attach basic execution policy to the role.
aws iam attach-role-policy \
        --role-name lambda-role \
        --policy-arn arn:aws:iam::aws:policy/service-role/AWSLambdaBasicExecutionRole

# Wait for the role to be created before proceeding.
aws iam wait role-exists --role-name lambda-role

# Create the Lambda function for DNA.
echo "Registering lambda-dna..."
aws lambda create-function \
        --function-name lambda-dna \
        --zip-file fileb://../webserver/target/webserver-1.0.0-SNAPSHOT-jar-with-dependencies.jar \
        --handler pt.ulisboa.tecnico.cnv.dna.DnaHandler \
        --runtime java11 \
        --timeout 5 \
        --memory-size 256 \
        --role arn:aws:iam::$AWS_ACCOUNT_ID:role/lambda-role

# Create the Lambda function for Fractals.
echo "Registering lambda-fractals..."
aws lambda create-function \
        --function-name lambda-fractals \
        --zip-file fileb://../webserver/target/webserver-1.0.0-SNAPSHOT-jar-with-dependencies.jar \
        --handler pt.ulisboa.tecnico.cnv.fractals.FractalsHandler \
        --runtime java11 \
        --timeout 5 \
        --memory-size 256 \
        --role arn:aws:iam::$AWS_ACCOUNT_ID:role/lambda-role

# Create the Lambda function for GrayScott.
echo "Registering lambda-grayscott..."
aws lambda create-function \
        --function-name lambda-grayscott \
        --zip-file fileb://../webserver/target/webserver-1.0.0-SNAPSHOT-jar-with-dependencies.jar \
        --handler pt.ulisboa.tecnico.cnv.grayscott.GrayScottHandler \
        --runtime java11 \
        --timeout 5 \
        --memory-size 256 \
        --role arn:aws:iam::$AWS_ACCOUNT_ID:role/lambda-role

echo "All functions successfully registered!"