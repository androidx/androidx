// Set a fairly long test timeout because some tests in collection
// (specifically insertManyRemoveMany) occasionally take 20+ seconds to complete.
var testTimeoutInMs = 3000 * 30
// disconnect timeout should be longer than test timeout so we don't disconnect before the timeout
// is reported.
var browserDisconnectTimeoutInMs = testTimeoutInMs + 5000
config.set({
  // https://karma-runner.github.io/6.4/config/configuration-file.html
    browserDisconnectTimeout: browserDisconnectTimeoutInMs,
    // Match Karma's ping and socket timeouts to the disconnect timeout so slow tests
    // don't disconnect before they finish. See b/593042403.
    pingTimeout: browserDisconnectTimeoutInMs,
    browserNoActivityTimeout: browserDisconnectTimeoutInMs,
    browserSocketTimeout: browserDisconnectTimeoutInMs,
    // Keep using HTTP polling so Karma doesn't upgrade to WebSocket mid-run, which can
    // deliver test results out of order and crash the Kotlin reporter. Don't use
    // ['websocket'] alone because Karma always connects with polling first.
    transports: ['polling'],
    processKillTimeout: testTimeoutInMs,
    concurrency: 1,
    client: {
      mocha: {
        timeout: testTimeoutInMs
      }
    }
});

// Flush stdout and stderr completely before exiting so truncated pipe output
// does not trigger KT-73911 / b/382336155 / b/593042403 when the Gradle daemon
// pauses while reading the pipe.
// Remove when https://youtrack.jetbrains.com/issue/KT-73911/ is resolved.
(function() {
  const originalExit = process.exit;
  let exiting = false;
  process.exit = function(code) {
    if (exiting) return;
    exiting = true;
    const exitCode = code !== undefined ? code : (process.exitCode || 0);
    process.exitCode = exitCode;
    const finish = () => originalExit(exitCode);
    // Safety net in case a stream callback never fires (kept unref'd so it
    // never delays normal shutdown; active libuv write requests keep the loop alive).
    const fallback = setTimeout(finish, 60000);
    fallback.unref();
    process.stdout.write('', () => {
      process.stderr.write('', () => {
        clearTimeout(fallback);
        finish();
      });
    });
  };
})();

// Remove once KT-83733 is resolved since this is a sqlite/sqlite-web-worker specific configuration.
;(function(config) {
    config.customHeaders = [
        {
          match: '.*',
          name: 'Cross-Origin-Opener-Policy',
          value: 'same-origin'
        },
        {
          match: '.*',
          name: 'Cross-Origin-Embedder-Policy',
          value: 'require-corp'
        }
      ];
})(config);