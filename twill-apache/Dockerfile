FROM propi/twill-apache-php-grpc:8.2.35.0 AS apache-base

# Use archived repositories for the legacy Debian Bullseye base.
RUN apt-get update && \
    apt-get install -y --no-install-recommends libpq-dev libonig-dev curl ca-certificates && \
    docker-php-ext-install bcmath pdo pdo_pgsql pgsql mbstring && \
    apt-get clean && \
    rm -rf /var/lib/apt/lists/* && \
    a2enmod rewrite headers proxy proxy_http deflate && \
    rm -f /etc/apache2/sites-enabled/000-default.conf

# Enable the same PHP settings and extensions in build and runtime stages.
COPY settings/php.ini /usr/local/etc/php/conf.d/lm-php.ini

# Match the frontend's Node reference and the pnpm release used by its checkout.
FROM node:24.18.0-bookworm-slim AS frontend-build
RUN npm install --global pnpm@11.25.0 --no-audit --no-fund
WORKDIR /build/frontend

# Install build dependencies as well: fonts and Vite config imports need them.
COPY frontend/package.json frontend/pnpm-lock.yaml frontend/pnpm-workspace.yaml ./
RUN --mount=type=cache,id=twill-frontend-pnpm,target=/pnpm/store \
    pnpm install --frozen-lockfile --prod=false --store-dir=/pnpm/store
COPY frontend/ ./
# This existing public value is fixed, with no operator build argument or env file.
RUN PUBLIC_SUPPORT_CONTACT=support@twill.app pnpm run build && \
    test -f build/200.html && test -f build/.htaccess && \
    test -d build/_app/immutable && test -f build/_app/version.json && \
    test -f build/service-worker.js && \
    cp build/200.html build/index.html
# A static asset must not replace an API, PHP or operational path in the image.
RUN for reserved in api scripts local-scripts settings lifecycle frontend _twill; do \
      if [ -e "build/$reserved" ] || [ -L "build/$reserved" ]; then \
        printf 'Frontend output conflicts with reserved path: %s\n' "$reserved" >&2; exit 1; \
      fi; \
    done

FROM apache-base AS dependencies
COPY --from=composer:2.9.8 /usr/bin/composer /usr/local/bin/composer
RUN apt-get update && \
    apt-get install -y --no-install-recommends unzip && \
    rm -rf /var/lib/apt/lists/*
ENV COMPOSER_ALLOW_SUPERUSER=1
WORKDIR /var/www/html/scripts

# Keep dependency downloads cached when only application sources change.
COPY scripts/composer.json scripts/composer.lock ./
RUN --mount=type=cache,target=/tmp/composer-cache \
    COMPOSER_CACHE_DIR=/tmp/composer-cache composer install \
      --no-dev --prefer-dist --no-interaction --no-progress \
      --no-autoloader --no-scripts --no-plugins

# The build context excludes host vendor; finalize autoloading with gRPC present.
COPY scripts/ ./
RUN find vendor -depth \( -name '.*' -o -name bin -o -name Tests -o -name tests \
      -o -name Test -o -name test -o -name phpunit -o -name 'phpunit.xml*' \
      -o -name __pycache__ \) -exec rm -rf -- {} + && \
    composer dump-autoload --no-dev --optimize --no-interaction --no-scripts && \
    composer check-platform-reqs --no-dev

# Collect the skills and the template of each bundled type. The folder customizations/ of
# the repository is a separate build context, see compose.yaml.
FROM apache-base AS type-files
COPY --from=customizations . /source
RUN mkdir /skills /templates && cd /source && \
    for type_dir in */; do \
      type_id="${type_dir%/}" && \
      cp -a "$type_id/skills" "/skills/$type_id" && \
      cp -a "$type_id/customization.json" "/templates/$type_id.customization.json" || exit 1; \
    done

# Start from the common runtime base, without Composer, unzip, or build caches.
FROM apache-base AS runtime
COPY --from=frontend-build /build/frontend/build/ /var/www/html/
COPY --from=dependencies /var/www/html/scripts/ /var/www/html/scripts/
COPY local-scripts/ /var/www/html/local-scripts/
COPY settings/httpd.conf /etc/apache2/sites-enabled/000-default.conf
COPY settings/security.conf /etc/apache2/conf-enabled/twill-security.conf
COPY lifecycle/ /opt/twill/lifecycle/
COPY --from=type-files /templates/ /opt/twill/lifecycle/
COPY --from=type-files /skills/ /opt/twill/default-skills/
RUN find /var/www/html/scripts /var/www/html/local-scripts /opt/twill/default-skills -type d -exec chmod 755 {} + && \
    find /var/www/html/scripts /var/www/html/local-scripts /opt/twill/default-skills -type f -exec chmod 644 {} + && \
    chmod 755 /opt/twill/lifecycle/entrypoint /opt/twill/lifecycle/healthcheck \
        /opt/twill/lifecycle/apply-customizations.sh && \
    printf 'ready\n' > /opt/twill/ready.txt

WORKDIR /var/www/html
ENTRYPOINT ["/opt/twill/lifecycle/entrypoint"]
CMD []
