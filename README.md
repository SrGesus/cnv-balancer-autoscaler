# cnv-balancer-autoscaler
Cloud Computing and Virtualization course project for 2026

## Nature@Cloud

This project contains the following sub-projects:

1. `fractals` - the Julia Set fractals workload
2. `dna` - the DNA Genome matcher workload
3. `grayscott` - the Gray-Scott reaction-diffusion workload
4. `webserver` - the web server exposing the functionality of the workloads

Refer to the `README.md` files of the sub-projects to get more details about each specific sub-project.

### How to build everything

1. Make sure your `JAVA_HOME` environment variable is set to Java 11+ distribution
2. Run `mvn clean package`


### Running
To run it locally, after building run:
```sh
java -cp webserver/target/webserver-1.0.0-SNAPSHOT-jar-with-dependencies.jar -Xbootclasspath/a:javassist/target/JavassistWrapper-1.0-jar-with-dependencies.jar -javaagent:webserver/target/webserver-1.0.0-SNAPSHOT-jar-with-dependencies.jar=ICount:pt.ulisboa.tecnico.cnv.fractals,pt.ulisboa.tecnico.cnv.grayscott,pt.ulisboa.tecnico.cnv.dna:output pt.ulisboa.tecnico.cnv.webserver.WebServer
```

To run it in aws, copy `scripts/config.example.sh` with your credentials and run the scripts:
```sh
cd scripts
./create-image.sh
./launch-deployment-template.sh
```

## Architecture

### Instrumentation

We are collecting the original ICount variables as well as counting the number of instructions that fall within a certain set considered memory accesses.

To allow handling many requests in different threads, these variables are a under a ThreadLocal object, these approach was chosen because it was measurably faster than having a HashMap from Thread id to record.

After experimental verification, the instrumentation still had an unbearably high overhead on GrayScott workloads (execution time taking over 300% longer), this is due to GrayScott having a large number of calls to small functions, to remedy this we felt forced to not register the method calls where the method was under a certain CodeLength (30 instructions), this reduced the overhead to around 15% in GrayScott (around 1-2% in other workloads).

### Autoscaling
The deployment script available at [./scripts/launch-deployment-template.sh](./scripts/launch-deployment-template.sh) has an autoscaling policy that consists of two cloudwatch alarms that trigger a scale up when the group cpu utilization hits 50% for 60 seconds and a scale down when the group cpu utilization hits 25% for 60 seconds.

The AWS Load Balancer is configured for http on port 80 serving the CNV-AutoScalingGroup.

