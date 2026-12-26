# NASA image and video library fixtures

`real-items.json` holds **real** items of NASA's image and video library, captured from `images-api.nasa.gov/search` on
2026-12-26 with no key. Each item is verbatim, in the shape of the live response (`collection.items`), chosen to cover the cases of
the matching rule (#31):

| nasa_id | What it is | What it is for |
| --- | --- | --- |
| `KSC-20260929-PH-JLS01_0211` | Image, "Crew-13 Mission Flag Raising", credited `NASA/Jonathan Shaban`, keyword `Crew-13` | A NASA-credited match, with a ~1920 by 1280 large size beside an 8192 by 5464 original |
| `KSC-20260925-PH-KLS01_0022` | Image, "Crew-13 FRR, OSB II", `NASA/Kim Shiflett`, keyword `Crew-13` | A second match, older |
| `KSC-20261129-PH-SPX01_0001` | Image, "NASA's CRS NG-25 Launch", credited `SpaceX`, keywords `CRS-25`, `NG-25` | Excluded: credited to others |
| `KSC-20261129-PH-NRG01_0001` | The same launch, credited `Northrop Grumman` | Excluded: credited to others |
| `KSC-20250724-PH-CSH02-0028` | Image with keyword `Artemis II` and **no photographer** | Excluded: it cannot be credited |
| `KSC-20261001-MH-CSH02-0001-CCP_SpaceX_Crew_13_High_Speed_Launch_Footage_Causeway-WON_M26153` | **Video**, credited `NASA/Cory S Huston`, keyword `Crew-13` | Excluded: not an image |

What the files do not hold is made in the tests and labelled SYNTHETIC there: the Launch and Event names and times they are tried
against (for example a Launch at `2027-03-01` to put a real item outside the window).
