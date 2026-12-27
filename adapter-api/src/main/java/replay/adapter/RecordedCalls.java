package replay.adapter;

/**
 * The calls production made to other services in one run, with the answers it got.
 *
 * <p>The tool creates one per run and closes it when the run ends or times out. It may be called
 * from any thread the handler starts for that run.
 *
 * <p>It has one method, so a unit test of an adapter passes a lambda and needs no test kit.
 */
@FunctionalInterface
public interface RecordedCalls {

  /**
   * The answer production got for the matching call of this run.
   *
   * <p><b>Matching.</b> Only this run's recorded calls to the same service and operation that have
   * not been answered yet are candidates. The first whose request equals {@code request}, after the
   * adapter's approved {@code ignore} and {@code mask} rules, answers. If none is equal, the one
   * whose request differs in the fewest places answers (the earliest recorded on a tie), and those
   * differences are reported at {@code call:<service>.<operation>:request/<path>}.
   *
   * <p>As long as every request equals a recorded one, a service called several times in a run is
   * therefore matched by what was asked, not by the order of asking. Once a request differs, the
   * order matters: it may take the answer of a recorded call that a later request equals, and that
   * later request then differs too. Read the first request difference of a run first.
   *
   * <p><b>No candidate left.</b> The run is an {@code unrecorded call}, named
   * {@code <service>.<operation>}. The tool records that first and then throws an unchecked
   * exception, from this call and from every later call of the run, so the verdict holds whatever
   * the handler returns or throws after it. Only the run time limit goes before it: a handler that
   * catches the exception and tries again until the limit is a {@code timeout}, so let it pass.
   *
   * <p><b>Names.</b> {@code service} and {@code operation} must be constants, and each a name
   * as {@link Name} says. They appear in the report, so one that looks like recorded data is refused:
   * the run is {@code unit failed} and this throws, as above.
   *
   * @param service the other service, as recorded, for example {@code "quota"}
   * @param operation the operation on it, as recorded, for example {@code "reserve"}
   * @param request the request as a JSON document, in the shape production recorded it
   * @return the recorded response, a JSON document
   * @throws IllegalStateException when the run has already ended or timed out; nothing changes
   * @throws RuntimeException when no recorded call is left or a name is malformed, as described
   */
  String answer(String service, String operation, String request);
}
