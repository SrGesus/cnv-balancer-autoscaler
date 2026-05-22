#!/usr/bin/env bash

source config.sh

# Create load balancer and configure health check.
aws elb create-load-balancer \
	--load-balancer-name CNV-LoadBalancer \
	--listeners "Protocol=HTTP,LoadBalancerPort=80,InstanceProtocol=HTTP,InstancePort=8000" \
	--availability-zones us-east-1a

aws elb configure-health-check \
	--load-balancer-name CNV-LoadBalancer \
	--health-check Target=HTTP:8000/test,Interval=30,UnhealthyThreshold=2,HealthyThreshold=10,Timeout=5

# Create Launch Template
aws ec2 create-launch-template \
	--launch-template-name CNV-LaunchTemplate \
	--version-description "v1" \
	--launch-template-data "{
		\"ImageId\": \"$(cat image.id)\",
		\"InstanceType\": \"t3.micro\",
		\"KeyName\": \"$AWS_KEYPAIR_NAME\",
		\"SecurityGroupIds\": [\"$AWS_SECURITY_GROUP\"],
		\"Monitoring\": {\"Enabled\": true}
}"

# Create auto scaling group with launch template.
aws autoscaling create-auto-scaling-group \
  	--auto-scaling-group-name CNV-AutoScalingGroup \
  	--launch-template LaunchTemplateName=CNV-LaunchTemplate,Version=1 \
  	--load-balancer-names CNV-LoadBalancer \
  	--availability-zones us-east-1a \
  	--health-check-type ELB \
  	--health-check-grace-period 60 \
  	--min-size 1 \
  	--max-size 3 \
  	--desired-capacity 1

SCALE_UP_ARN=$(aws autoscaling put-scaling-policy \
  --auto-scaling-group-name CNV-AutoScalingGroup \
  --policy-name CNV-IncreaseGroupSize \
  --scaling-adjustment 1 \
  --adjustment-type ChangeInCapacity \
  --cooldown 60 \
  --query 'PolicyARN' \
  --output text)

# Create High CPU cloudwatch alarm
aws cloudwatch put-metric-alarm \
  --alarm-name CNV-HighCPUUtilization \
  --alarm-description "Scale up when CPU > 50% for 60 seconds" \
  --actions-enabled \
  --alarm-actions "$SCALE_UP_ARN" \
  --metric-name CPUUtilization \
  --namespace AWS/EC2 \
  --statistic Average \
  --dimensions Name=AutoScalingGroupName,Value=CNV-AutoScalingGroup \
  --period 60 \
  --threshold 50 \
  --comparison-operator GreaterThanThreshold \
  --evaluation-periods 1 \
  --datapoints-to-alarm 1


SCALE_DOWN_ARN=$(aws autoscaling put-scaling-policy \
  --auto-scaling-group-name CNV-AutoScalingGroup \
  --policy-name CNV-DecreaseGroupSize \
  --scaling-adjustment -1 \
  --adjustment-type ChangeInCapacity \
  --cooldown 60 \
  --query 'PolicyARN' \
  --output text)

# Create Low CPU cloudwatch alarm
aws cloudwatch put-metric-alarm \
  --alarm-name CNV-LowCPUUtilization \
  --alarm-description "Scale down when CPU < 25% for 60 seconds" \
  --actions-enabled \
  --alarm-actions "$SCALE_DOWN_ARN" \
  --metric-name CPUUtilization \
  --namespace AWS/EC2 \
  --statistic Average \
  --dimensions Name=AutoScalingGroupName,Value=CNV-AutoScalingGroup \
  --period 60 \
  --threshold 25 \
  --comparison-operator LessThanThreshold \
  --evaluation-periods 1 \
  --datapoints-to-alarm 1
