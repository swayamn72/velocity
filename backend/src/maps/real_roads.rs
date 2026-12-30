//! Asks the real Geoapify about real roads and places around Mumbai and Lonavala, to see how
//! good its data is. It needs our key and uses about 100 credits, so it only runs when asked:
//! `cargo test real_roads -- --ignored --nocapture`

use super::geoapify::{Geoapify, URL};
use super::{Kind, Maps, Point};
use uuid::Uuid;

const BANDRA: Point = Point {
    lat: 19.0596,
    lng: 72.8295,
};
/// Next to a pier, so a route could take a boat.
const GATEWAY: Point = Point {
    lat: 18.9220,
    lng: 72.8347,
};
const LONAVALA: Point = Point {
    lat: 18.7546,
    lng: 73.4062,
};
const KHOPOLI: Point = Point {
    lat: 18.7866,
    lng: 73.3458,
};
const PUNE: Point = Point {
    lat: 18.5204,
    lng: 73.8567,
};
const MAHABALESHWAR: Point = Point {
    lat: 17.9237,
    lng: 73.6586,
};
const ALIBAG: Point = Point {
    lat: 18.6414,
    lng: 72.8722,
};
const NASHIK: Point = Point {
    lat: 19.9975,
    lng: 73.7898,
};
const MALSHEJ: Point = Point {
    lat: 19.3400,
    lng: 73.7750,
};

#[tokio::test]
#[ignore = "asks the real Geoapify"]
async fn around_mumbai_and_lonavala() {
    let key = std::env::var("GEOAPIFY_KEY").expect("set GEOAPIFY_KEY");
    let maps = Maps::new(Some(Geoapify::new(URL, key).unwrap()), 1000);
    let rider = Uuid::nil();

    println!("\nROADS");
    for (name, places) in [
        ("Bandra - Lonavala", vec![BANDRA, LONAVALA]),
        (
            "Bandra - Khopoli - Lonavala",
            vec![BANDRA, KHOPOLI, LONAVALA],
        ),
        ("Bandra - Gateway of India", vec![BANDRA, GATEWAY]),
        ("Bandra - Pune", vec![BANDRA, PUNE]),
        ("Pune - Mahabaleshwar", vec![PUNE, MAHABALESHWAR]),
        ("Bandra - Alibag", vec![BANDRA, ALIBAG]),
        ("Bandra - Nashik", vec![BANDRA, NASHIK]),
        ("Bandra - Malshej Ghat", vec![BANDRA, MALSHEJ]),
    ] {
        match maps.route(rider, &places).await {
            Ok(route) => {
                let roads: Vec<_> = route.turns.iter().filter_map(|t| t.road.as_ref()).collect();
                let unnamed = route.turns.len() - roads.len();
                // Motorcycles are not allowed on it.
                let expressway = roads.iter().any(|road| road.contains("Expressway"));
                println!(
                    "{name}: {:.0} km, {} min, {} turns ({unnamed} without a road name), \
                     expressway: {expressway}, line {} kB",
                    f64::from(route.meters) / 1000.0,
                    route.seconds / 60,
                    route.turns.len(),
                    route.line.len() / 1000,
                );
                for turn in route.turns.iter().filter(|turn| turn.meters > 3000) {
                    println!(
                        "    {:>5.1} km  {}",
                        f64::from(turn.meters) / 1000.0,
                        turn.text
                    );
                }
            }
            Err(error) => println!("{name}: {error:?}"),
        }
    }

    println!("\nPLACES");
    for text in [
        "Tiger Point",
        "Lions Point Lonavala",
        "Khopoli",
        "Bandra Bandstand",
        "Marine Drive",
        "Gateway of India",
        "Malshej Ghat",
        "Lavasa",
        "Imagica",
        "Cafe Mondegar",
        "Leopold Cafe",
        "Hill Road",
        "Panvel Station",
        "Datta Snacks",
        "Bhushi Dam",
        "Pawna Lake",
        "Royal Enfield",
        "Kashid Beach",
        "Matheran",
        "Tamhini Ghat",
        "khop",
        "marine dr",
        "mahabal",
    ] {
        match maps.search(rider, text, Some(BANDRA)).await {
            Ok(places) => {
                println!("{text}: {} found", places.len());
                for place in places.iter().take(3) {
                    println!(
                        "    {} | {} | area {} | {:.0} km away",
                        place.name,
                        place.address.as_deref().unwrap_or("-"),
                        place.area.as_deref().unwrap_or("-"),
                        BANDRA.meters_to(place.point) / 1000.0,
                    );
                }
            }
            Err(error) => println!("{text}: {error:?}"),
        }
    }

    println!("\nNEARBY");
    for (name, point) in [
        ("Bandra", BANDRA),
        ("Khopoli", KHOPOLI),
        ("Malshej", MALSHEJ),
    ] {
        for kind in [Kind::Fuel, Kind::Food, Kind::Repair, Kind::Hospital] {
            match maps.nearby(rider, kind, point).await {
                Ok(places) => {
                    let closest: Vec<_> = places
                        .iter()
                        .take(3)
                        .map(|found| {
                            let km = point.meters_to(found.place.point) / 1000.0;
                            format!("{} {km:.1} km", found.place.name)
                        })
                        .collect();
                    println!(
                        "{name}, {kind:?}: {} found. {}",
                        places.len(),
                        closest.join(", ")
                    );
                }
                Err(error) => println!("{name}, {kind:?}: {error:?}"),
            }
        }
    }

    println!("\nPINS");
    for (name, point) in [
        ("Bandra", BANDRA),
        ("Tiger Point", LONAVALA),
        ("Pune", PUNE),
    ] {
        match maps.name_of(rider, point).await {
            Ok(place) => match &*place {
                Some(place) => println!("{name}: {} | {:?}", place.name, place.area),
                None => println!("{name}: nothing"),
            },
            Err(error) => println!("{name}: {error:?}"),
        }
    }
}
