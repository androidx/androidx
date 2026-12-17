#!/bin/bash
set -e

# Function to determine whether this is a postsubmit build
setup_is_postsubmit() {
  if [ -n "${BUILD_NUMBER:-}" ] && [[ "${BUILD_NUMBER:-}" != P* ]]; then
    IS_POSTSUBMIT=true
  else
    IS_POSTSUBMIT=false
  fi
  export IS_POSTSUBMIT
}

# Function to setup common environment variables
setup_build_env_vars() {
  CHECKOUT_DIR="$(cd ../../.. && pwd)"
  export CHECKOUT_DIR
  OUT_DIR="$CHECKOUT_DIR/out"
  if [ "$DIST_DIR" == "" ]; then
    DIST_DIR="$OUT_DIR/dist"
  fi
  export DIST_DIR
  setup_is_postsubmit
}
