export function AtomicDesign() {
  return (
    <>
      <p className="theme-preview__title">Colors & bg-colors levels for Dark/White Mode</p>
      <div className="theme-preview__level-one">
        --bg-color_level1 & --color_level1
        <div className="theme-preview__level-two">
          --bg-color_level2 & --color_level2
          <p className="theme-preview__level-two-half">--bg-color_level25</p>
          <div className="theme-preview__level-three">--bg-color_level3 & --color_level3</div>
        </div>
      </div>
    </>
  );
}
