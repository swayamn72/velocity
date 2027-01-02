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
        VStack(spacing: 22) {
            Spacer()
            Text("Are you OK?").text(.big)
            Text("It looks like you crashed. The group is asked for help in")
                .multilineTextAlignment(.center)
            Text(timerInterval: Date.now...max(.now, deadline), countsDown: true)
                .font(.custom("HankenGrotesk-Bold", fixedSize: 88))
                .monospacedDigit()
                .multilineTextAlignment(.center)
            Spacer()
            // Very large, because hands may be shaking or in gloves.
            Button { live.imOK() } label: {
                Text("I'm OK").text(.big).frame(minHeight: 92)
            }
            .buttonStyle(.go())
            Button { live.helpNow() } label: {
                Text("Ask for help now").text(.heading).frame(minHeight: 60)
            }
            .buttonStyle(.go(.help))
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background { Rectangle().fill(Theme.page).ignoresSafeArea() }
        .velocityLook()
    }
}
