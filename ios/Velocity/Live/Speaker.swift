import AVFoundation
import Observation

/// Says the next turn aloud, so that riders can keep their eyes on the road.
@Observable
final class Speaker {
    private static let key = "spokenDirections"

    /// Remembered for the next ride.
    var isOn = UserDefaults.standard.object(forKey: Speaker.key) as? Bool ?? true {
        didSet {
            UserDefaults.standard.set(isOn, forKey: Speaker.key)
            if !isOn { voice.stopSpeaking(at: .immediate) }
        }
    }
    @ObservationIgnored private let voice: AVSpeechSynthesizer

    init() {
        voice = AVSpeechSynthesizer()
        // iOS then makes music quieter for a moment, and the walkie-talkie keeps its own sound.
        voice.usesApplicationAudioSession = false
    }

    func say(_ text: String) {
        guard isOn else { return }
        let words = AVSpeechUtterance(string: text)
        // The names of roads sound best in Indian English.
        words.voice = AVSpeechSynthesisVoice(language: "en-IN")
        voice.speak(words)
    }

    func stop() { voice.stopSpeaking(at: .immediate) }
}
