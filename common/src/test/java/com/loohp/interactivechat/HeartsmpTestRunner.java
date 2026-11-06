package com.loohp.interactivechat;

import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;

import java.io.PrintWriter;

/**
 * Entry point for heartsmp-test.sh. Arguments are test class names.
 */
public class HeartsmpTestRunner {

    public static void main(String[] args) {
        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request();
        for (String name : args) {
            request.selectors(DiscoverySelectors.selectClass(name));
        }
        Launcher launcher = LauncherFactory.create();
        SummaryGeneratingListener listener = new SummaryGeneratingListener();
        launcher.execute(request.build(), listener);
        TestExecutionSummary summary = listener.getSummary();
        for (TestExecutionSummary.Failure failure : summary.getFailures()) {
            Throwable exception = failure.getException();
            System.out.println("FAILED " + failure.getTestIdentifier().getDisplayName() + ": " + exception.getClass().getSimpleName() + " " + String.valueOf(exception.getMessage()).split("\n")[0]);
        }
        System.out.println("tests: " + summary.getTestsFoundCount() + ", passed: " + summary.getTestsSucceededCount() + ", failed: " + summary.getTestsFailedCount());
        if (summary.getTestsFoundCount() == 0) {
            summary.printTo(new PrintWriter(System.out));
        }
        System.exit(summary.getTestsFailedCount() == 0 && summary.getTestsFoundCount() > 0 ? 0 : 1);
    }

}
