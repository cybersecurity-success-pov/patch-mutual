# Runtime image for API testing. The WAR is built on the host by run.sh
# (host Gradle already handles the JDK 11 + corporate TLS setup), then copied here.
FROM tomcat:9-jdk8

RUN groupadd tomcat && useradd -m -g tomcat tomcat

COPY app/altoromutual.war /usr/local/tomcat/webapps/ROOT.war
RUN chown -R tomcat:tomcat /usr/local/tomcat

USER tomcat
EXPOSE 8080
