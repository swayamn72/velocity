import SwiftUI

extension View {
    /// Covers the screen after a possible crash, until the rider answers or time is up.
    func crashCheck(_ live: LiveRide?) -> some View {
        overlay {
            if let live, let deadline = live.crashDeadline {
                CrashCheck(live: live, deadline: deadline)
            }
        }
        .sensoryFeedback(.error, trigger: live?.crashDeadline)
    }
}

private struct CrashCheck: View {
    let live: LiveRide
    let deadline: Date

    var body: some View {
        VStack(spacing: 24) {
            Spacer()
            Text("Are you OK?").font(.largeTitle.bold())
            Text("It looks like you crashed. The group is asked for help in")
                .multilineTextAlignment(.center)
            Text(timerInterval: Date.now...max(.now, deadline), countsDown: true)
                .font(.system(size: 72, weight: .bold).monospacedDigit())
                .multilineTextAlignment(.center)
            Spacer()
            // Very large, because hands may be shaking or in gloves.
            Button { live.imOK() } label: {
                Text("I'm OK").font(.title.bold()).frame(maxWidth: .infinity, minHeight: 90)
            }
            .buttonStyle(.borderedProminent)
            Button { live.helpNow() } label: {
                Text("Ask for help now").font(.title3.bold())
                    .frame(maxWidth: .infinity, minHeight: 56)
            }
            .buttonStyle(.bordered)
            .tint(.red)
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(.background)
    }
}
