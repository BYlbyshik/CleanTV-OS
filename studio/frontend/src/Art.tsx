/** A small vector landscape for the TV, rendered entirely offline. */
export function Television() {
  const mountain =
    "M0 168 19 157 45 169 66 155 79 161 105 145 115 148 140 134 153 126 186 147 200 141 219 147 247 128 267 126 290 108 304 114 313 98 331 91 339 80 350 77 363 91 377 96 390 88 412 105 420 103 450 112 450 232 0 232Z";
  return (
    <svg className="tv-art" aria-hidden="true" viewBox="0 0 560 364" fill="none">
      <defs>
        <linearGradient id="glass" x2=".01" y2="1">
          <stop stopColor="#0d2347" />
          <stop offset=".46" stopColor="#25728e" />
          <stop offset=".77" stopColor="#81dfca" />
          <stop offset="1" stopColor="#f8eab2" />
        </linearGradient>
        <linearGradient id="ice" x1="0" x2=".82" y1=".35" y2=".6">
          <stop stopColor="#7bc2c9" />
          <stop offset=".5" stopColor="#3e9da9" />
          <stop offset="1" stopColor="#2b527b" />
        </linearGradient>
        <linearGradient id="water" x2=".1" y2="1">
          <stop stopColor="#81d3c4" />
          <stop offset=".4" stopColor="#307891" />
          <stop offset="1" stopColor="#102d4c" />
        </linearGradient>
        <linearGradient id="aurora" x2=".2" y2="1">
          <stop stopColor="#10dbcd" stopOpacity="0" />
          <stop offset=".66" stopColor="#1cd6c8" stopOpacity=".4" />
          <stop offset="1" stopColor="#85ffce" stopOpacity=".84" />
        </linearGradient>
        <linearGradient id="metal" x1=".2" x2=".6" y2="1">
          <stop stopColor="#aadad7" />
          <stop offset=".1" stopColor="#335766" />
          <stop offset=".58" stopColor="#1c2a39" />
          <stop offset=".87" stopColor="#0e1b25" />
          <stop offset="1" stopColor="#577384" />
        </linearGradient>
        <linearGradient id="legs">
          <stop stopColor="#4e717b" />
          <stop offset=".25" stopColor="#1b2b35" />
          <stop offset="1" stopColor="#050e16" />
        </linearGradient>
        <radialGradient id="sun">
          <stop stopColor="#fffae5" stopOpacity=".95" />
          <stop offset="1" stopColor="#ffd997" stopOpacity="0" />
        </radialGradient>
        <radialGradient id="ground">
          <stop stopColor="#06111c" />
          <stop offset="1" stopColor="#06111c" stopOpacity="0" />
        </radialGradient>
        <clipPath id="screen">
          <rect width="450" height="253" rx="3" />
        </clipPath>
      </defs>
      <ellipse cx="273" cy="317" rx="273" ry="17" fill="url(#ground)" />
      <path d="M92 282 68 316H84L110 282M464 282 490 316H474L447 282" fill="url(#legs)" stroke="#48606b" />
      <path d="M71 315h12l23-30H97M487 315h-12l-23-30h9" fill="#060d12" />
      <rect x="46" y="24" width="467" height="271" rx="9" fill="url(#metal)" />
      <rect x="48" y="26" width="463" height="267" rx="7" fill="#071219" />
      <rect x="267" y="288" width="25" height="1" rx=".5" fill="#76929e" />
      <circle cx="488" cy="288.5" r="1" fill="#81ebbd" />
      <g transform="translate(54 32)" clipPath="url(#screen)">
        <rect width="450" height="219" fill="url(#glass)" />
        {Array.from({ length: 87 }, (_, i) => (
          <circle
            key={i}
            cx={(i * 179 + 14) % 451}
            cy={(i * 589) % 113}
            r={i % 9 === 0 ? 1.12 : 0.6}
            fill="white"
            opacity={0.3 + (i % 6) / 10}
          />
        ))}
        <path d="M-10 118C40 45 86 137 185 63S307 66 402 -25L71 -60Z" fill="url(#aurora)" opacity=".8" />
        <path d="M-10 86C46 28 76 101 159 56S290 35 314 -20H46Z" fill="url(#aurora)" opacity=".76" />
        <path d="M-10 93C83 26 55 123 207 38S350 95 460 -18L-30 -38Z" fill="url(#aurora)" opacity=".46" />
        <path d="M-10 119C40 45 86 137 185 63S307 66 402 -25" stroke="#90ffd4" strokeOpacity=".48" />
        <circle cx="170" cy="137" r="100" fill="url(#sun)" />
        <circle cx="170" cy="137" r="22" fill="#fffadc" />
        <path
          d="M0 170 54 144 99 154 126 142 142 147 160 142 186 151 230 117 244 121 275 97 329 131 385 97 450 137V204H0Z"
          fill="#9ad1cf"
          opacity=".8"
        />
        <path d={mountain} fill="url(#ice)" />
        <path
          d="m242 139 25-13 22-18-5 15 13-7-8 16-9-2-29 17m65-51 16-5 7-11 11-3-7 12-1 6-12 5-6 13-20 10 16-21m-180 31 13-7-15 17-11-3-19 12"
          fill="#b9eedb"
        />
        <path
          d="m350 77 14 14 15 6 14 16-17-5 14 15-7 15-21-19-2-18-8-7m-6 10-6 17-29 11 8 3-66 33 49-46 17-7 9-11"
          fill="#1d5b7d"
        />
        <path
          d="M450 108 431 115 399 112 372 122 339 136 314 127 280 146 248 149 194 176 135 184 450 202ZM0 94 32 108 46 125 86 137 108 155 148 164 190 190 0 200Z"
          fill="#195372"
        />
        <path
          d="M0 128 37 142 59 158 109 173 156 185 0 202ZM450 140 408 146 378 151 351 166 294 175 241 188 450 201Z"
          fill="#173958"
        />
        <rect y="187" width="450" height="66" fill="url(#water)" />
        <ellipse cx="171" cy="192" rx="90" ry="73" fill="url(#sun)" opacity=".8" />
        {Array.from({ length: 24 }, (_, i) => (
          <path
            key={i}
            d={`M${144 + ((i * 29) % 40)} ${188 + i * 2.7}h${((i * 9) % 33) + 2}`}
            stroke="#fffacc"
            strokeWidth=".8"
            opacity={1 - i / 27}
          />
        ))}
        <path
          d="M0 149 49 167 78 173 106 187 134 190 45 197 119 222 0 253ZM450 131 396 154 344 167 312 181 262 192 338 197 250 231 374 253H450Z"
          fill="#0b2a46"
        />
        {Array.from({ length: 84 }, (_, i) => {
          const x = i < 40 ? i * 2.8 : 310 + (i - 40) * 3.3;
          const y = i < 40 ? 153 + x * 0.37 : 185 - (x - 310) * 0.37;
          const scale = ((i * 37) % 31) * 0.045 + 0.15;
          return (
            <path
              key={i}
              transform={`translate(${x} ${y}) scale(${scale})`}
              d="M0-22 4-12H2L6-5H3L8 4H-7L-3-5H-5L-2-12H-4Z"
              fill="#0b2a46"
            />
          );
        })}
        <path
          d="M0 157 37 172 64 177 84 190 30 201 143 242 151 253H0ZM450 154 362 170 336 182 301 191 384 192 327 216 300 222 218 253H450Z"
          fill="#081d32"
        />
        <path d="M0 0H330L50 253H0Z" fill="#fff" opacity=".032" />
      </g>
    </svg>
  );
}

export function Wordmark() {
  return (
    <div className="brand">
      <svg aria-hidden="true" viewBox="0 0 44 44" fill="none">
        <rect x="1" y="5" width="42" height="31" rx="10" fill="var(--accent)" />
        <path
          d="M29 15a9.5 9.5 0 1 0 0 11"
          stroke="var(--on-accent)"
          strokeWidth="4.5"
          strokeLinecap="round"
        />
        <path d="M24 21h7" stroke="var(--on-accent)" strokeWidth="4" strokeLinecap="round" />
        <path d="M16 40h12" stroke="var(--accent)" strokeWidth="3" strokeLinecap="round" />
      </svg>
      <span>
        CleanTV<small>Studio</small>
      </span>
    </div>
  );
}
