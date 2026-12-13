# Source - https://stackoverflow.com/a
# Posted by Mark O'Connor, modified by community. See post 'Timeline' for change history
# Retrieved 2025-11-08, License - CC BY-SA 4.0

#
# Build stage
#
FROM maven:3.9.7-eclipse-temurin-21-alpine AS build
# git is needed by the buildnumber plugin to put the git SHA in about.properties (otherwise it is "na")
RUN apk add --no-cache git
ENV HOME=/usr/app
RUN mkdir -p $HOME
WORKDIR $HOME
ADD . $HOME
RUN --mount=type=cache,target=/root/.m2 mvn -f $HOME/pom.xml clean package -DskipTests

#
# PyMOL build stage
#
# PyMOL built from source with msgpack-c: that is what gives it BinaryCIF support, which the image job
# (eppic.imgs.RenderImages) needs, and which none of the prebuilt ones have (Ubuntu's is 2.5.x, and the 3.1.0
# of conda-forge and of pip are built without msgpack-c). Built as a wheel against a conda-forge env at the
# same prefix as the runtime one below.
FROM eclipse-temurin:21-jre-jammy AS pymol-build
RUN apt-get update && apt-get -yqq install bzip2 git
ARG PYMOL_VERSION=3.1.0
RUN curl -Ls https://micro.mamba.pm/api/micromamba/linux-64/latest | tar -xj -C /usr/local bin/micromamba \
    && micromamba create -y -p /opt/pymol -c conda-forge python=3.12 pip setuptools wheel numpy \
       cxx-compiler cmake ninja make glew glm libpng freetype libxml2 libxml2-devel libnetcdf msgpack-cxx libgl-devel libglu \
    && micromamba clean -a -y
RUN git clone --depth 1 -b v${PYMOL_VERSION} https://github.com/schrodinger/pymol-open-source /src/pymol
# header-only, needed by PyMOL's MMTF/BinaryCIF code once msgpack is found. Not on conda-forge
ARG MMTF_CPP_VERSION=v1.1.0
RUN git clone --depth 1 -b ${MMTF_CPP_VERSION} https://github.com/rcsb/mmtf-cpp /src/mmtf-cpp \
    && cp -r /src/mmtf-cpp/include/* /opt/pymol/include/
# PREFIX_PATH: PyMOL's setup.py only looks for headers and libs in the env's prefix if its path says "conda"
RUN cd /src/pymol \
    && PATH=/opt/pymol/bin:$PATH PREFIX_PATH=/opt/pymol \
       /opt/pymol/bin/pip wheel -v --no-build-isolation --no-deps -w /wheels . > /build.log 2>&1 \
    || (tail -50 /build.log; exit 1)
# fail here, not at runtime, if msgpack was not found (PyMOL builds without it otherwise, with no BinaryCIF)
RUN grep -q "MMTF_MSGPACK_USE_CPP11" /build.log && ! grep -q "_PYMOL_NO_MSGPACKC" /build.log

#
# Package stage
#
FROM eclipse-temurin:21-jre-jammy

# OTHER DEPENDENCIES: pymol. graphviz, mmseqs2, blast
RUN apt-get update && apt-get -yqq install ncbi-blast+ graphviz bzip2
# PyMOL, from the pymol-build stage, in a conda-forge env with its runtime libs. PIL is used from PyMOL's python
# to write the thumbnails as palette pngs (see PymolRunner and render_thumbnails.py).
COPY --from=pymol-build /wheels /wheels
RUN curl -Ls https://micro.mamba.pm/api/micromamba/linux-64/latest | tar -xj -C /usr/local bin/micromamba \
    && micromamba create -y -p /opt/pymol -c conda-forge python=3.12 pip numpy pillow glew libpng freetype libxml2 libnetcdf libgl libglu \
    && micromamba clean -a -y \
    && /opt/pymol/bin/pip install --no-deps /wheels/*.whl \
    && rm -rf /wheels
# /usr/bin/pymol is the PYMOL_EXE of the eppic_cli.conf files. A launcher rather than a link, so that only PyMOL
# sees the env's libs, not java or the other tools
RUN printf '#!/bin/sh\nLD_LIBRARY_PATH=/opt/pymol/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH} exec /opt/pymol/bin/pymol "$@"\n' > /usr/bin/pymol \
    && chmod +x /usr/bin/pymol
ENV mmsdir=/opt/mmseqs2
RUN mkdir -p $mmsdir
# Download the AVX2 binary provided by mmseqs2 developers. More info at https://github.com/soedinglab/MMseqs2
# Note that the binary available at https://mmseqs.com/latest/mmseqs-static_avx2.tar.gz seems to be for the latest commit.
# We now point to a stable release. Whenever we need to upgrade we need to change the version below (see releases tab in github)
RUN curl -L "https://github.com/soedinglab/MMseqs2/releases/download/13-45111/mmseqs-linux-avx2.tar.gz" > /opt/mmseqs-static-avx2.tar.gz
# this unpacks it under mmseqs2
RUN tar -zxvf /opt/mmseqs-static-avx2.tar.gz -C $mmsdir --strip-components=1
RUN ln -s $mmsdir/bin/mmseqs /usr/local/bin/mmseqs

# JAVA from here
# Build arg to choose which module
ARG MODULE=eppic-cli
ARG JAR_FILE=/usr/app/${MODULE}/target/*${MODULE}*.jar
COPY --from=build ${JAR_FILE} /app/runner.jar
# Always include eppic-cli.jar (for use in the eppic-rest image for user jobs processing)
COPY --from=build /usr/app/eppic-cli/target/*eppic-cli*.jar /app/eppic-cli.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/runner.jar"]

# Then build the 3 images with:
#  docker build --build-arg MODULE=eppic-cli -t eppic-cli:latest .
#  docker build --build-arg MODULE=eppic-dbtools -t eppic-dbtools:latest .
#  docker build --build-arg MODULE=eppic-rest -t eppic-rest:latest .
# In the eppic-rest image, the CLI can be run with:
#  docker run --entrypoint java eppic-rest:latest -jar /app/eppic-cli.jar <args>