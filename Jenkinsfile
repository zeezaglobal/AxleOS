// Builds and deploys AxleOS on the Jenkins server itself (Docker on the same host).
//   Web: https://axleos.zeezaglobal.ca -> web container on 127.0.0.1:3010
//   API: https://api.zeezaglobal.ca    -> api container on 127.0.0.1:3011
// Secrets come from /opt/axleos/axleos.env on the server (not in git).
pipeline {
    agent any

    options {
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '10'))
        timeout(time: 90, unit: 'MINUTES')
    }

    environment {
        IMAGE_TAG    = "${env.BUILD_NUMBER}"
        ENV_FILE     = '/opt/axleos/axleos.env'
        COMPOSE      = "docker compose -p axleos --env-file /opt/axleos/axleos.env -f deploy/docker-compose.yml"
        DOCKER_BUILDKIT = '1'
    }

    stages {
        stage('Build images') {
            when { branch 'main' }
            steps {
                sh '''
                    docker build -f deploy/Dockerfile --target server \
                        -t axleos-server:$IMAGE_TAG -t axleos-server:latest .
                    docker build -f deploy/Dockerfile --target web \
                        -t axleos-web:$IMAGE_TAG -t axleos-web:latest .
                '''
            }
        }

        stage('Deploy') {
            when { branch 'main' }
            steps {
                sh '$COMPOSE up -d --remove-orphans'
            }
        }

        stage('Smoke test') {
            when { branch 'main' }
            steps {
                sh '''
                    for i in $(seq 1 40); do
                        if curl -fsS -o /dev/null http://127.0.0.1:3011/ && \
                           curl -fsS -o /dev/null http://127.0.0.1:3010/ && \
                           curl -fsS -o /dev/null http://127.0.0.1:3010/api/; then
                            echo "API and web are up"
                            exit 0
                        fi
                        sleep 3
                    done
                    echo "Smoke test failed"
                    $COMPOSE ps
                    $COMPOSE logs --tail 80 api web
                    exit 1
                '''
            }
        }

        stage('Cleanup old images') {
            when { branch 'main' }
            steps {
                sh '''
                    for img in axleos-server axleos-web; do
                        docker images "$img" --format '{{.Tag}}' | grep -E '^[0-9]+$' | sort -rn | \
                            tail -n +4 | xargs -r -I{} docker rmi "$img:{}" || true
                    done
                    docker image prune -f >/dev/null || true
                '''
            }
        }
    }

    post {
        success { echo "AxleOS build ${env.BUILD_NUMBER} deployed" }
        failure { echo "AxleOS build ${env.BUILD_NUMBER} failed" }
    }
}
