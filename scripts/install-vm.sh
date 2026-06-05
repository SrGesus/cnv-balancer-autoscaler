#!/usr/bin/env bash

source config.sh

# Install java.
cmd="sudo yum update -y; sudo yum install java-11-amazon-corretto-devel.x86_64 -y;"
ssh -o StrictHostKeyChecking=no -i $AWS_EC2_SSH_KEYPAIR_PATH ec2-user@$(cat instance.dns) $cmd

# Install web server.
scp -o StrictHostKeyChecking=no -i $AWS_EC2_SSH_KEYPAIR_PATH $DIR/../webserver/target/webserver-1.0.0-SNAPSHOT-jar-with-dependencies.jar $DIR/../javassist/target/JavassistWrapper-1.0-jar-with-dependencies.jar $DIR/../scripts/config.sh ec2-user@$(cat instance.dns):
# -r $DIR/../output/
# # Build web server.
# cmd="javac WebServer.java"
# ssh -o StrictHostKeyChecking=no -i $AWS_EC2_SSH_KEYPAIR_PATH ec2-user@$(cat instance.dns) $cmd

# Setup web server to start on instance launch.
cmd='echo -e "#!/usr/bin/env bash\ncd /home/ec2-user\nsource config.sh\njava -cp /home/ec2-user/webserver-1.0.0-SNAPSHOT-jar-with-dependencies.jar -Xbootclasspath/a:/home/ec2-user/JavassistWrapper-1.0-jar-with-dependencies.jar -javaagent:/home/ec2-user/webserver-1.0.0-SNAPSHOT-jar-with-dependencies.jar=ICount:pt.ulisboa.tecnico.cnv.fractals,pt.ulisboa.tecnico.cnv.grayscott,pt.ulisboa.tecnico.cnv.dna:output pt.ulisboa.tecnico.cnv.webserver.WebServer > /home/ec2-user/webserver.log 2>&1" | sudo tee /etc/rc.d/rc.local; sudo chmod +x /etc/rc.d/rc.local'
ssh -o StrictHostKeyChecking=no -i $AWS_EC2_SSH_KEYPAIR_PATH ec2-user@$(cat instance.dns) $cmd
